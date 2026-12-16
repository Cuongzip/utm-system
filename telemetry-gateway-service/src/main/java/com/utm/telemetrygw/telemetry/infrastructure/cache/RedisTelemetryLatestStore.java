package com.utm.telemetrygw.telemetry.infrastructure.cache;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.port.EncodedTelemetry;
import com.utm.telemetrygw.telemetry.application.port.PreEncodedJson;
import com.utm.telemetrygw.telemetry.application.port.TelemetryLatestStore;
import com.utm.telemetrygw.telemetry.infrastructure.cache.TelemetryLatestRedisScripts.KeyWrite;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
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
    private final ObjectWriter telemetryWriter;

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
        this.telemetryWriter = this.objectMapper.writerFor(TelemetryRecordVm.class);
    }

    public static String droneRedisKey(String droneId) {
        return DRONE_KEY_PREFIX + droneId.trim();
    }

    public static String flightRedisKey(String flightId) {
        return FLIGHT_KEY_PREFIX + flightId.trim();
    }

    @Override
    public EncodedTelemetry encode(TelemetryRecordVm vm) {
        if (vm == null) {
            return null;
        }
        try {
            return new EncodedTelemetry(vm, PreEncodedJson.ofUtf8(telemetryWriter.writeValueAsBytes(vm)));
        } catch (Exception ex) {
            log.debug("Failed to encode telemetry record for drone {}: {}", vm.droneId(), ex.getMessage());
            return EncodedTelemetry.unencoded(vm);
        }
    }

    @Override
    public void cacheLatestIfNewer(TelemetryRecordVm vm) {
        if (vm == null) {
            return;
        }
        cacheLatestBatchIfNewer(List.of(EncodedTelemetry.unencoded(vm)));
    }

    @Override
    public void cacheLatestBatchIfNewer(List<EncodedTelemetry> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Map<String, EncodedTelemetry> droneWinners = new LinkedHashMap<>(records.size());
        Map<String, EncodedTelemetry> flightWinners = new LinkedHashMap<>(records.size());
        for (EncodedTelemetry candidate : records) {
            if (candidate == null) {
                continue;
            }
            TelemetryRecordVm vm = candidate.record();
            if (vm.droneId() != null && !vm.droneId().isBlank()) {
                droneWinners.merge(vm.droneId(), candidate, RedisTelemetryLatestStore::pickNewerEncoded);
            }
            if (vm.flightId() != null && !vm.flightId().isBlank()) {
                flightWinners.merge(vm.flightId(), candidate, RedisTelemetryLatestStore::pickNewerEncoded);
            }
        }
        if (droneWinners.isEmpty() && flightWinners.isEmpty()) {
            return;
        }
        ZonedDateTime staleCutoff = ZonedDateTime.now().minusMinutes(CACHE_STALE_MINUTES);
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        List<KeyWrite> pendingWrites = redisTemplate != null
                ? new ArrayList<>(droneWinners.size() + flightWinners.size())
                : null;
        Map<TelemetryRecordVm, PreEncodedJson> lazilyEncoded = null;

        if (!droneWinners.isEmpty()) {
            pruneCacheIfOversized(latestByDroneCache, staleCutoff);
            for (Map.Entry<String, EncodedTelemetry> entry : droneWinners.entrySet()) {
                EncodedTelemetry candidate = entry.getValue();
                TelemetryRecordVm vm = candidate.record();
                if (latestByDroneCache.merge(entry.getKey(), vm, RedisTelemetryLatestStore::pickNewerRecord) == vm
                        && pendingWrites != null) {
                    lazilyEncoded = appendKeyWrite(pendingWrites, droneRedisKey(entry.getKey()), candidate, lazilyEncoded);
                }
            }
        }
        if (!flightWinners.isEmpty()) {
            pruneCacheIfOversized(latestByFlightCache, staleCutoff);
            for (Map.Entry<String, EncodedTelemetry> entry : flightWinners.entrySet()) {
                EncodedTelemetry candidate = entry.getValue();
                TelemetryRecordVm vm = candidate.record();
                if (latestByFlightCache.merge(entry.getKey(), vm, RedisTelemetryLatestStore::pickNewerRecord) == vm
                        && pendingWrites != null) {
                    lazilyEncoded = appendKeyWrite(pendingWrites, flightRedisKey(entry.getKey()), candidate, lazilyEncoded);
                }
            }
        }
        if (pendingWrites != null && !pendingWrites.isEmpty()) {
            TelemetryLatestRedisScripts.writeBatchIfNewer(redisTemplate, pendingWrites, REDIS_TTL);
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
                if (hydrated != null && !hydrated.isEmpty()) {
                    List<EncodedTelemetry> batch = new ArrayList<>(hydrated.size());
                    for (TelemetryRecordVm vm : hydrated) {
                        if (vm != null) {
                            batch.add(EncodedTelemetry.unencoded(vm));
                        }
                    }
                    cacheLatestBatchIfNewer(batch);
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

    private Map<TelemetryRecordVm, PreEncodedJson> appendKeyWrite(
            List<KeyWrite> pendingWrites,
            String key,
            EncodedTelemetry candidate,
            Map<TelemetryRecordVm, PreEncodedJson> lazilyEncoded) {
        PreEncodedJson payload = candidate.payload();
        Map<TelemetryRecordVm, PreEncodedJson> cache = lazilyEncoded;
        if (payload == null) {
            if (cache != null) {
                payload = cache.get(candidate.record());
            }
            if (payload == null) {
                EncodedTelemetry encoded = encode(candidate.record());
                payload = encoded != null ? encoded.payload() : null;
                if (payload != null) {
                    if (cache == null) {
                        cache = new java.util.IdentityHashMap<>();
                    }
                    cache.put(candidate.record(), payload);
                }
            }
        }
        if (payload != null) {
            pendingWrites.add(new KeyWrite(key, candidate.record(), payload));
        }
        return cache;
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

    private static EncodedTelemetry pickNewerEncoded(EncodedTelemetry existing, EncodedTelemetry candidate) {
        return pickNewerRecord(existing.record(), candidate.record()) == candidate.record() ? candidate : existing;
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
