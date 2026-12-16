package com.utm.flightops.flight.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: RedisWeatherFeedReader")
class RedisWeatherFeedReaderTest {

    @Mock
    private ObjectProvider<StringRedisTemplate> redisProvider;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;

    @Test
    @DisplayName("Should return LIVE DegradedData when fresh weather snapshot exists in Redis")
    void getWeatherGoNoGo_freshCacheHit_returnsLive() throws Exception {
        Instant now = Instant.parse("2026-12-13T10:05:00Z");
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);
        WeatherGoNoGoSnapshot snapshot = new WeatherGoNoGoSnapshot(
                "hub-1", "Hub SGN", "GO", 4.0, 5.5, 180, 10000.0, "VFR", "VVTS", "METAR", List.of());
        AisSnapshotEnvelope<WeatherGoNoGoSnapshot> envelope = AisSnapshotEnvelope.fresh(
                snapshot, now.minusSeconds(60), Duration.ofMinutes(10), "weather-ais-redis");

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.weatherHubKey("hub-1")))
                .thenReturn(objectMapper.writeValueAsString(envelope));

        RedisWeatherFeedReader reader = RedisWeatherFeedReader.createForTest(redisProvider, objectMapper, fixedClock);
        DegradedData<WeatherGoNoGoSnapshot> result = reader.getWeatherGoNoGo("hub-1");

        assertThat(result.isLive()).isTrue();
        assertThat(result.data()).isEqualTo(snapshot);
    }

    @Test
    @DisplayName("Should return STALE_CACHE DegradedData when cached weather snapshot passed staleAfter")
    void getWeatherGoNoGo_expiredCacheHit_returnsStaleCache() throws Exception {
        Instant fetched = Instant.parse("2026-12-13T10:00:00Z");
        Clock fixedClock = Clock.fixed(fetched.plus(Duration.ofMinutes(15)), ZoneOffset.UTC);
        WeatherGoNoGoSnapshot snapshot = new WeatherGoNoGoSnapshot(
                "hub-1", "Hub SGN", "NO_GO", 18.0, 22.0, 90, 2000.0, "IFR", "VVTS", "METAR", List.of("High wind"));
        AisSnapshotEnvelope<WeatherGoNoGoSnapshot> envelope = AisSnapshotEnvelope.fresh(
                snapshot, fetched, Duration.ofMinutes(10), "weather-ais-redis");

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.weatherHubKey("hub-1")))
                .thenReturn(objectMapper.writeValueAsString(envelope));

        RedisWeatherFeedReader reader = RedisWeatherFeedReader.createForTest(redisProvider, objectMapper, fixedClock);
        DegradedData<WeatherGoNoGoSnapshot> result = reader.getWeatherGoNoGo("hub-1");

        assertThat(result.status()).isEqualTo(DegradedData.Status.STALE_CACHE);
        assertThat(result.isAvailable()).isTrue();
        assertThat(result.data().verdict()).isEqualTo("NO_GO");
        assertThat(result.degradedSources()).containsExactly("weather-ais-redis");
    }

    @Test
    @DisplayName("Should return UNAVAILABLE DegradedData on cold cache, missing Redis bean, or Redis outage")
    void getWeatherGoNoGo_coldOrUnavailableRedis_returnsUnavailable() {
        RedisWeatherFeedReader reader = RedisWeatherFeedReader.createForTest(redisProvider, objectMapper, Clock.systemUTC());

        when(redisProvider.getIfAvailable()).thenReturn(null);
        DegradedData<WeatherGoNoGoSnapshot> noBean = reader.getWeatherGoNoGo("hub-1");
        assertThat(noBean.status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(noBean.isAvailable()).isFalse();

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.weatherHubKey("hub-1"))).thenReturn(null);
        DegradedData<WeatherGoNoGoSnapshot> cold = reader.getWeatherGoNoGo("hub-1");
        assertThat(cold.status()).isEqualTo(DegradedData.Status.UNAVAILABLE);

        when(valueOperations.get(AisRedisKeys.weatherHubKey("hub-1")))
                .thenThrow(new RuntimeException("Redis connection refused"));
        DegradedData<WeatherGoNoGoSnapshot> error = reader.getWeatherGoNoGo("hub-1");
        assertThat(error.status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        reader.shutdownRefreshExecutor();
    }

    @Test
    @DisplayName("Caches hub weather for 5s, serves stale while revalidating once between 5s and 30s, and reloads synchronously after 30s")
    void getWeatherGoNoGo_swrCache_coalescesReadsAndRefreshes() throws Exception {
        Instant t0 = Instant.parse("2026-12-16T10:00:00Z");
        AtomicReference<Instant> nowRef = new AtomicReference<>(t0);
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return nowRef.get();
            }
        };
        WeatherGoNoGoSnapshot v1 = new WeatherGoNoGoSnapshot(
                "hub-1", "Hub 1", "GO", 3.0, 4.0, 180, 10000.0, "VFR", "VVTS", "METAR", List.of());
        WeatherGoNoGoSnapshot v2 = new WeatherGoNoGoSnapshot(
                "hub-1", "Hub 1", "MARGINAL", 9.0, 12.0, 200, 8000.0, "VFR", "VVTS", "METAR", List.of("Wind"));
        WeatherGoNoGoSnapshot v3 = new WeatherGoNoGoSnapshot(
                "hub-1", "Hub 1", "NO_GO", 16.0, 20.0, 210, 3000.0, "IFR", "VVTS", "METAR", List.of("Storm"));
        String key = AisRedisKeys.weatherHubKey("hub-1");
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(key))
                .thenReturn(objectMapper.writeValueAsString(AisSnapshotEnvelope.fresh(v1, t0, Duration.ofMinutes(10), "weather-ais-redis")))
                .thenReturn(objectMapper.writeValueAsString(AisSnapshotEnvelope.fresh(v2, t0.plusSeconds(6), Duration.ofMinutes(10), "weather-ais-redis")))
                .thenReturn(objectMapper.writeValueAsString(AisSnapshotEnvelope.fresh(v3, t0.plusSeconds(50), Duration.ofMinutes(10), "weather-ais-redis")));

        RedisWeatherFeedReader reader = RedisWeatherFeedReader.createForTest(redisProvider, objectMapper, mutableClock);
        AtomicReference<Runnable> pending = new AtomicReference<>();
        AtomicInteger submitted = new AtomicInteger();
        Executor capturing = task -> {
            submitted.incrementAndGet();
            pending.set(task);
        };
        try {
            assertThat(reader.getWeatherGoNoGo("hub-1", capturing).data()).isEqualTo(v1);
            nowRef.set(t0.plusSeconds(4));
            assertThat(reader.getWeatherGoNoGo(" hub-1 ", capturing).data()).isEqualTo(v1);
            verify(valueOperations, times(1)).get(key);
            assertThat(submitted.get()).isZero();

            nowRef.set(t0.plusSeconds(6));
            assertThat(reader.getWeatherGoNoGo("hub-1", capturing).data()).isEqualTo(v1);
            assertThat(reader.getWeatherGoNoGo("hub-1", capturing).data()).isEqualTo(v1);
            assertThat(submitted.get()).isEqualTo(1);

            pending.get().run();
            assertThat(reader.getWeatherGoNoGo("hub-1", capturing).data()).isEqualTo(v2);
            verify(valueOperations, times(2)).get(key);

            nowRef.set(t0.plusSeconds(50));
            assertThat(reader.getWeatherGoNoGo("hub-1", capturing).data()).isEqualTo(v3);
            verify(valueOperations, times(3)).get(key);
        } finally {
            reader.shutdownRefreshExecutor();
        }
    }

    @Test
    @DisplayName("Evicts cached entry when background refresh finds missing Redis key")
    void getWeatherGoNoGo_backgroundRefreshMissingKey_evictsCachedEntry() throws Exception {
        Instant t0 = Instant.parse("2026-12-16T10:00:00Z");
        AtomicReference<Instant> nowRef = new AtomicReference<>(t0);
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return nowRef.get();
            }
        };
        WeatherGoNoGoSnapshot v1 = new WeatherGoNoGoSnapshot(
                "hub-2", "Hub 2", "GO", 2.0, 3.0, 90, 10000.0, "VFR", "VVTS", "METAR", List.of());
        String key = AisRedisKeys.weatherHubKey("hub-2");
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(key))
                .thenReturn(objectMapper.writeValueAsString(AisSnapshotEnvelope.fresh(v1, t0, Duration.ofMinutes(10), "weather-ais-redis")))
                .thenReturn(null)
                .thenReturn(null);

        RedisWeatherFeedReader reader = RedisWeatherFeedReader.createForTest(redisProvider, objectMapper, mutableClock);
        try {
            assertThat(reader.getWeatherGoNoGo("hub-2", Runnable::run).isLive()).isTrue();
            nowRef.set(t0.plusSeconds(6));
            assertThat(reader.getWeatherGoNoGo("hub-2", Runnable::run).isLive()).isTrue();
            assertThat(reader.getWeatherGoNoGo("hub-2", Runnable::run).status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        } finally {
            reader.shutdownRefreshExecutor();
        }
    }
}
