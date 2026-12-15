package com.utm.registry.airspace.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.registry.airspace.api.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.OpenaipZonesSnapshot;
import com.utm.contracts.ais.OpenaipZonesSnapshot.OpenaipZoneSnapshot;
import com.utm.contracts.common.DegradedData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
public class RedisOpenaipFeedReader implements OpenaipFeedReader {

    private static final String SOURCE = "weather-ais-openaip";
    private static final TypeReference<AisSnapshotEnvelope<OpenaipZonesSnapshot>> ENVELOPE_TYPE =
            new TypeReference<>() {
            };

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public RedisOpenaipFeedReader(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            Clock clock) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolvedMapper = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolvedMapper != null ? resolvedMapper : CommonJacksonConfig.SHARED_MAPPER;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public static RedisOpenaipFeedReader withDependencies(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            Clock clock) {
        ObjectProvider<ObjectMapper> mapperProvider = new ObjectProvider<>() {
            @Override
            public ObjectMapper getObject() {
                return objectMapper;
            }

            @Override
            public ObjectMapper getIfAvailable() {
                return objectMapper;
            }

            @Override
            public ObjectMapper getIfUnique() {
                return objectMapper;
            }
        };
        return new RedisOpenaipFeedReader(redisTemplateProvider, mapperProvider, clock);
    }

    @Override
    public DegradedData<List<OpenaipAirspaceItemVm>> getOpenaipAirspaces() {
        StringRedisTemplate redisTemplate = redisTemplateProvider != null
                ? redisTemplateProvider.getIfAvailable()
                : null;
        if (redisTemplate == null) {
            log.warn("Redis template unavailable while reading OpenAIP zones from {}", AisRedisKeys.OPENAIP_ZONES);
            return DegradedData.unavailable(SOURCE);
        }
        try {
            String raw = redisTemplate.opsForValue().get(AisRedisKeys.OPENAIP_ZONES);
            if (raw == null || raw.isBlank()) {
                log.debug("Cold Redis cache for OpenAIP key {}", AisRedisKeys.OPENAIP_ZONES);
                return DegradedData.unavailable(SOURCE);
            }
            AisSnapshotEnvelope<OpenaipZonesSnapshot> envelope = objectMapper.readValue(raw, ENVELOPE_TYPE);
            if (envelope == null) {
                return DegradedData.unavailable(SOURCE);
            }
            DegradedData<OpenaipZonesSnapshot> degradedSnapshot = envelope.toDegradedData(clock.instant(), SOURCE);
            if (!degradedSnapshot.isAvailable()) {
                return DegradedData.unavailable(degradedSnapshot.degradedSources(), degradedSnapshot.asOf());
            }
            List<OpenaipAirspaceItemVm> items = degradedSnapshot.data().airspaces().stream()
                    .filter(Objects::nonNull)
                    .map(this::toItemVm)
                    .toList();
            return new DegradedData<>(
                    degradedSnapshot.status(),
                    items,
                    degradedSnapshot.degradedSources(),
                    degradedSnapshot.asOf());
        } catch (Exception ex) {
            log.warn("Failed to read OpenAIP zones from Redis key {}: {}", AisRedisKeys.OPENAIP_ZONES, ex.getMessage());
            return DegradedData.unavailable(SOURCE);
        }
    }

    private OpenaipAirspaceItemVm toItemVm(OpenaipZoneSnapshot zone) {
        GeoJsonPolygonVm geometry = null;
        if (zone.geometry() != null) {
            try {
                geometry = objectMapper.convertValue(zone.geometry(), GeoJsonPolygonVm.class);
            } catch (IllegalArgumentException ex) {
                log.debug("Skipping unconvertible OpenAIP geometry for zone {}: {}", zone.id(), ex.getMessage());
            }
        }
        return new OpenaipAirspaceItemVm(
                zone.id(),
                zone.name(),
                zone.type(),
                zone.severity(),
                zone.lowerLimitM(),
                zone.upperLimitM(),
                geometry);
    }
}
