package com.utm.flightops.flight.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;

@Service
@Slf4j
public class RedisWeatherFeedReader implements WeatherFeedReader {

    private static final String SOURCE = "weather-ais-redis";
    private static final TypeReference<AisSnapshotEnvelope<WeatherGoNoGoSnapshot>> ENVELOPE_TYPE =
            new TypeReference<>() {
            };

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public RedisWeatherFeedReader(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            ObjectProvider<Clock> clockProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolvedMapper = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        Clock resolvedClock = clockProvider != null ? clockProvider.getIfAvailable() : null;
        this.objectMapper = resolvedMapper != null ? resolvedMapper : CommonJacksonConfig.SHARED_MAPPER;
        this.clock = resolvedClock != null ? resolvedClock : Clock.systemUTC();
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

    @Override
    public DegradedData<WeatherGoNoGoSnapshot> getWeatherGoNoGo(String hubId) {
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
        String key = AisRedisKeys.weatherHubKey(hubId);
        try {
            String raw = redisTemplate.opsForValue().get(key);
            if (raw == null || raw.isBlank()) {
                log.debug("Cold Redis cache for weather snapshot key {}", key);
                return DegradedData.unavailable(SOURCE);
            }
            AisSnapshotEnvelope<WeatherGoNoGoSnapshot> envelope = objectMapper.readValue(raw, ENVELOPE_TYPE);
            if (envelope == null) {
                return DegradedData.unavailable(SOURCE);
            }
            return envelope.toDegradedData(clock.instant(), SOURCE);
        } catch (Exception ex) {
            log.warn("Failed to read weather snapshot for hub {} from Redis key {}: {}", hubId, key, ex.getMessage());
            return DegradedData.unavailable(SOURCE);
        }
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
