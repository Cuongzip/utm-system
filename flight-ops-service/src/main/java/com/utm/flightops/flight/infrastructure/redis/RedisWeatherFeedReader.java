package com.utm.flightops.flight.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.starter.config.CommonJacksonConfig;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

@Service
@Slf4j
public class RedisWeatherFeedReader implements WeatherFeedReader {

    static final long SWR_TTL_MS = 5_000L;
    static final long MAX_STALE_SERVE_MS = 30_000L;
    private static final long REFRESH_FAILURE_BACKOFF_MS = 2_000L;
    private static final int MAX_CACHE_ENTRIES = 1_024;
    private static final int LOCK_STRIPES = 32;
    private static final String SOURCE = "weather-ais-redis";
    private static final TypeReference<AisSnapshotEnvelope<WeatherGoNoGoSnapshot>> ENVELOPE_TYPE =
            new TypeReference<>() {
            };

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectReader envelopeReader;
    private final Clock clock;
    private final ConcurrentHashMap<String, CachedHubWeather> cache = new ConcurrentHashMap<>();
    private final ReentrantLock[] loadLocks = new ReentrantLock[LOCK_STRIPES];
    private final ExecutorService refreshExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public RedisWeatherFeedReader(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            ObjectProvider<Clock> clockProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolvedMapper = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        Clock resolvedClock = clockProvider != null ? clockProvider.getIfAvailable() : null;
        ObjectMapper effectiveMapper = resolvedMapper != null ? resolvedMapper : CommonJacksonConfig.SHARED_MAPPER;
        this.envelopeReader = effectiveMapper.readerFor(ENVELOPE_TYPE);
        this.clock = resolvedClock != null ? resolvedClock : Clock.systemUTC();
        for (int i = 0; i < LOCK_STRIPES; i++) {
            this.loadLocks[i] = new ReentrantLock();
        }
    }

    public static RedisWeatherFeedReader createForTest(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            Clock clock) {
        return new RedisWeatherFeedReader(
                redisTemplateProvider,
                objectMapper != null ? new StaticProvider<>(objectMapper) : null,
                clock != null ? new StaticProvider<>(clock) : null);
    }

    @PreDestroy
    void shutdownRefreshExecutor() {
        refreshExecutor.shutdown();
    }

    @Override
    public DegradedData<WeatherGoNoGoSnapshot> getWeatherGoNoGo(String hubId) {
        return getWeatherGoNoGo(hubId, refreshExecutor);
    }

    DegradedData<WeatherGoNoGoSnapshot> getWeatherGoNoGo(String hubId, Executor executor) {
        if (hubId == null || hubId.isBlank()) {
            return DegradedData.unavailable(SOURCE);
        }
        StringRedisTemplate redisTemplate = redisTemplateProvider != null
                ? redisTemplateProvider.getIfAvailable()
                : null;
        if (redisTemplate == null) {
            log.warn("Redis template unavailable while reading weather snapshot for hub {}", hubId);
            return DegradedData.unavailable(SOURCE);
        }
        String normalizedHubId = hubId.trim();
        Instant now = clock.instant();
        long nowMs = now.toEpochMilli();
        CachedHubWeather entry = cache.get(normalizedHubId);
        if (entry != null) {
            long ageMs = nowMs - entry.cachedAtMs;
            if (ageMs >= 0L && ageMs < MAX_STALE_SERVE_MS) {
                DegradedData<WeatherGoNoGoSnapshot> view = entry.envelope.toDegradedData(now, SOURCE);
                boolean becameStale = !entry.staleAtFetch && !view.isLive();
                if (ageMs >= SWR_TTL_MS || becameStale) {
                    triggerBackgroundRefresh(normalizedHubId, entry, nowMs, executor);
                }
                return view;
            }
        }
        return loadSynchronously(normalizedHubId, redisTemplate);
    }

    private DegradedData<WeatherGoNoGoSnapshot> loadSynchronously(
            String normalizedHubId, StringRedisTemplate redisTemplate) {
        ReentrantLock lock = loadLocks[Math.floorMod(normalizedHubId.hashCode(), LOCK_STRIPES)];
        lock.lock();
        try {
            Instant now = clock.instant();
            long nowMs = now.toEpochMilli();
            CachedHubWeather entry = cache.get(normalizedHubId);
            if (entry != null) {
                long ageMs = nowMs - entry.cachedAtMs;
                if (ageMs >= 0L && ageMs < SWR_TTL_MS) {
                    DegradedData<WeatherGoNoGoSnapshot> view = entry.envelope.toDegradedData(now, SOURCE);
                    if (entry.staleAtFetch || view.isLive()) {
                        return view;
                    }
                }
            }
            FetchResult fetched = fetchFromRedis(normalizedHubId, redisTemplate, now);
            if (fetched.cacheableEnvelope != null) {
                storeEntry(normalizedHubId, new CachedHubWeather(
                        fetched.cacheableEnvelope, nowMs, !fetched.result.isLive()), nowMs);
            } else if (fetched.missing && entry != null) {
                cache.remove(normalizedHubId, entry);
            }
            return fetched.result;
        } finally {
            lock.unlock();
        }
    }

    private void triggerBackgroundRefresh(
            String normalizedHubId, CachedHubWeather observed, long triggerNowMs, Executor executor) {
        if (triggerNowMs < observed.nextRetryAtMs || !observed.refreshing.compareAndSet(false, true)) {
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    if (cache.get(normalizedHubId) != observed) {
                        return;
                    }
                    StringRedisTemplate redisTemplate = redisTemplateProvider != null
                            ? redisTemplateProvider.getIfAvailable()
                            : null;
                    if (redisTemplate == null) {
                        observed.nextRetryAtMs = clock.instant().toEpochMilli() + REFRESH_FAILURE_BACKOFF_MS;
                        return;
                    }
                    Instant now = clock.instant();
                    long nowMs = now.toEpochMilli();
                    FetchResult fetched = fetchFromRedis(normalizedHubId, redisTemplate, now);
                    if (fetched.cacheableEnvelope != null) {
                        CachedHubWeather refreshed = new CachedHubWeather(
                                fetched.cacheableEnvelope, nowMs, !fetched.result.isLive());
                        cache.compute(normalizedHubId, (k, cur) ->
                                (cur == null || cur == observed || cur.cachedAtMs <= nowMs) ? refreshed : cur);
                    } else if (fetched.missing) {
                        cache.remove(normalizedHubId, observed);
                    } else {
                        observed.nextRetryAtMs = nowMs + REFRESH_FAILURE_BACKOFF_MS;
                    }
                } finally {
                    observed.refreshing.set(false);
                }
            });
        } catch (RuntimeException ex) {
            observed.refreshing.set(false);
            log.debug("Skipped background weather cache refresh for hub {}: {}", normalizedHubId, ex.getMessage());
        }
    }

    private FetchResult fetchFromRedis(String normalizedHubId, StringRedisTemplate redisTemplate, Instant now) {
        String key = AisRedisKeys.weatherHubKey(normalizedHubId);
        try {
            String raw = redisTemplate.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                log.debug("Cold Redis cache for weather snapshot key {}", key);
                return new FetchResult(DegradedData.unavailable(SOURCE), null, true);
            }
            AisSnapshotEnvelope<WeatherGoNoGoSnapshot> envelope = envelopeReader.readValue(raw);
            if (envelope == null) {
                return new FetchResult(DegradedData.unavailable(SOURCE), null, true);
            }
            DegradedData<WeatherGoNoGoSnapshot> degraded = envelope.toDegradedData(now, SOURCE);
            if (!degraded.isAvailable()) {
                return new FetchResult(degraded, null, true);
            }
            return new FetchResult(degraded, envelope, false);
        } catch (Exception ex) {
            log.warn("Failed to read weather snapshot for hub {} from Redis key {}: {}",
                    normalizedHubId, key, ex.getMessage());
            return new FetchResult(DegradedData.unavailable(SOURCE), null, false);
        }
    }

    private void storeEntry(String normalizedHubId, CachedHubWeather next, long nowMs) {
        if (cache.size() >= MAX_CACHE_ENTRIES && !cache.containsKey(normalizedHubId)) {
            Iterator<Map.Entry<String, CachedHubWeather>> it = cache.entrySet().iterator();
            while (it.hasNext() && cache.size() >= MAX_CACHE_ENTRIES) {
                long ageMs = nowMs - it.next().getValue().cachedAtMs;
                if (ageMs < 0L || ageMs >= MAX_STALE_SERVE_MS) {
                    it.remove();
                }
            }
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                Iterator<String> keys = cache.keySet().iterator();
                if (keys.hasNext()) {
                    cache.remove(keys.next());
                }
            }
        }
        cache.put(normalizedHubId, next);
    }

    private static final class CachedHubWeather {
        final AisSnapshotEnvelope<WeatherGoNoGoSnapshot> envelope;
        final long cachedAtMs;
        final boolean staleAtFetch;
        final AtomicBoolean refreshing = new AtomicBoolean(false);
        volatile long nextRetryAtMs;

        CachedHubWeather(AisSnapshotEnvelope<WeatherGoNoGoSnapshot> envelope, long cachedAtMs, boolean staleAtFetch) {
            this.envelope = envelope;
            this.cachedAtMs = cachedAtMs;
            this.staleAtFetch = staleAtFetch;
        }
    }

    private record FetchResult(
            DegradedData<WeatherGoNoGoSnapshot> result,
            AisSnapshotEnvelope<WeatherGoNoGoSnapshot> cacheableEnvelope,
            boolean missing) {
    }

    private record StaticProvider<T>(T value) implements ObjectProvider<T> {
        @Override
        public T getObject() {
            return value;
        }

        @Override
        public T getObject(Object... args) {
            return value;
        }

        @Override
        public T getIfAvailable() {
            return value;
        }

        @Override
        public T getIfUnique() {
            return value;
        }
    }
}
