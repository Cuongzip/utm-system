package com.utm.telemetrygw.telemetry.infrastructure.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.port.TelemetryLatestStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

@Component
@Slf4j
public class RedisTelemetryLatestStore implements TelemetryLatestStore {

    public static final String DRONE_KEY_PREFIX = "utm:telemetry:latest:drone:";
    public static final String FLIGHT_KEY_PREFIX = "utm:telemetry:latest:flight:";

    private static final int MAX_LATEST_CACHE_ENTRIES = 2000;
    private static final long CACHE_STALE_MINUTES = 30L;
    private static final Duration REDIS_TTL = Duration.ofMinutes(CACHE_STALE_MINUTES);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;

    private final Map<String, TelemetryRecordVm> latestByDroneCache = new ConcurrentHashMap<>();
    private final Map<String, TelemetryRecordVm> latestByFlightCache = new ConcurrentHashMap<>();
    private final AtomicBoolean activeCacheHydrated = new AtomicBoolean(false);
    private final ReentrantLock activeCacheHydrationLock = new ReentrantLock();

    public RedisTelemetryLatestStore(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
    }

    public static String droneRedisKey(String droneId) {
        return DRONE_KEY_PREFIX + droneId.trim();
    }

    public static String flightRedisKey(String flightId) {
        return FLIGHT_KEY_PREFIX + flightId.trim();
    }

    @Override
    public void cacheLatestIfNewer(TelemetryRecordVm vm) {
        if (vm == null) {
            return;
        }
        ZonedDateTime staleCutoff = ZonedDateTime.now().minusMinutes(CACHE_STALE_MINUTES);
        if (vm.droneId() != null && !vm.droneId().isBlank()) {
            pruneCacheIfOversized(latestByDroneCache, staleCutoff);
            TelemetryRecordVm winner = latestByDroneCache.merge(
                    vm.droneId(), vm, RedisTelemetryLatestStore::pickNewerRecord);
            if (winner == vm) {
                writeToRedis(droneRedisKey(vm.droneId()), vm);
            }
        }
        if (vm.flightId() != null && !vm.flightId().isBlank()) {
            pruneCacheIfOversized(latestByFlightCache, staleCutoff);
            TelemetryRecordVm winner = latestByFlightCache.merge(
                    vm.flightId(), vm, RedisTelemetryLatestStore::pickNewerRecord);
            if (winner == vm) {
                writeToRedis(flightRedisKey(vm.flightId()), vm);
            }
        }
    }

    @Override
    public Optional<TelemetryRecordVm> getLatestByDroneId(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        TelemetryRecordVm local = latestByDroneCache.get(droneId);
        if (local != null) {
            return Optional.of(local);
        }
        Optional<TelemetryRecordVm> fromRedis = readFromRedis(droneRedisKey(droneId));
        fromRedis.ifPresent(vm -> latestByDroneCache.merge(droneId, vm, RedisTelemetryLatestStore::pickNewerRecord));
        return fromRedis;
    }

    @Override
    public Optional<TelemetryRecordVm> getLatestByFlightId(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }
        TelemetryRecordVm local = latestByFlightCache.get(flightId);
        if (local != null) {
            return Optional.of(local);
        }
        Optional<TelemetryRecordVm> fromRedis = readFromRedis(flightRedisKey(flightId));
        fromRedis.ifPresent(vm -> latestByFlightCache.merge(flightId, vm, RedisTelemetryLatestStore::pickNewerRecord));
        return fromRedis;
    }

    @Override
    public List<TelemetryRecordVm> getActiveSnapshots(
            ZonedDateTime cutoff,
            Supplier<List<TelemetryRecordVm>> coldHydrationLoader) {
        if (activeCacheHydrated.get()) {
            return filterActiveCached(cutoff);
        }

        activeCacheHydrationLock.lock();
        try {
            if (!activeCacheHydrated.get()) {
                List<TelemetryRecordVm> hydrated = coldHydrationLoader.get();
                if (hydrated != null) {
                    for (TelemetryRecordVm vm : hydrated) {
                        cacheLatestIfNewer(vm);
                    }
                }
                activeCacheHydrated.set(true);
            }
        } finally {
            activeCacheHydrationLock.unlock();
        }
        return filterActiveCached(cutoff);
    }

    private List<TelemetryRecordVm> filterActiveCached(ZonedDateTime cutoff) {
        return latestByDroneCache.values().stream()
                .filter(vm -> vm != null && (vm.timestamp() == null || !vm.timestamp().isBefore(cutoff)))
                .sorted(Comparator.comparing(
                        TelemetryRecordVm::timestamp,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private void writeToRedis(String key, TelemetryRecordVm vm) {
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        if (redisTemplate == null) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(vm);
            redisTemplate.opsForValue().set(key, json, REDIS_TTL);
        } catch (Exception ex) {
            log.debug("Failed to write telemetry cache key {} to Redis: {}", key, ex.getMessage());
        }
    }

    private Optional<TelemetryRecordVm> readFromRedis(String key) {
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        if (redisTemplate == null) {
            return Optional.empty();
        }
        try {
            String raw = redisTemplate.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                return Optional.empty();
            }
            return Optional.ofNullable(objectMapper.readValue(raw, TelemetryRecordVm.class));
        } catch (Exception ex) {
            log.debug("Failed to read telemetry cache key {} from Redis: {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    private StringRedisTemplate resolveRedisTemplate() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    private static TelemetryRecordVm pickNewerRecord(TelemetryRecordVm existing, TelemetryRecordVm candidate) {
        if (existing == null) {
            return candidate;
        }
        if (candidate == null) {
            return existing;
        }
        if (existing.timestamp() == null) {
            return candidate;
        }
        if (candidate.timestamp() == null) {
            return existing;
        }
        return candidate.timestamp().isAfter(existing.timestamp()) ? candidate : existing;
    }

    private static void pruneCacheIfOversized(Map<String, TelemetryRecordVm> cache, ZonedDateTime staleCutoff) {
        if (cache.size() <= MAX_LATEST_CACHE_ENTRIES) {
            return;
        }
        cache.entrySet().removeIf(entry -> {
            TelemetryRecordVm val = entry.getValue();
            return val == null || val.timestamp() == null || val.timestamp().isBefore(staleCutoff);
        });
        if (cache.size() > MAX_LATEST_CACHE_ENTRIES) {
            int excess = cache.size() - MAX_LATEST_CACHE_ENTRIES;
            var iterator = cache.keySet().iterator();
            while (excess > 0 && iterator.hasNext()) {
                iterator.next();
                iterator.remove();
                excess--;
            }
        }
    }
}
