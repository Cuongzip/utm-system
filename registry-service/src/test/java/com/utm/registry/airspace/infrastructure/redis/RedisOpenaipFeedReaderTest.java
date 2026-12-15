package com.utm.registry.airspace.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.OpenaipZonesSnapshot;
import com.utm.contracts.ais.OpenaipZonesSnapshot.OpenaipZoneSnapshot;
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
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: RedisOpenaipFeedReader")
class RedisOpenaipFeedReaderTest {

    @Mock
    private ObjectProvider<StringRedisTemplate> redisProvider;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;

    @Test
    @DisplayName("Should return LIVE OpenAIP zones with converted GeoJsonPolygonVm when cache is fresh")
    void getOpenaipAirspaces_freshCache_returnsLiveZones() throws Exception {
        Instant now = Instant.parse("2026-12-13T12:05:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        Map<String, Object> polyMap = Map.of(
                "type", "Polygon",
                "coordinates", List.of(List.of(
                        List.of(106.64, 10.81),
                        List.of(106.66, 10.81),
                        List.of(106.66, 10.83),
                        List.of(106.64, 10.81))));
        OpenaipZonesSnapshot snapshot = new OpenaipZonesSnapshot(
                1, true, "VN", now.minusSeconds(30),
                List.of(new OpenaipZoneSnapshot("oa-1", "VVTS CTR", "CTR", "warning", 0.0, 500.0, polyMap)));
        AisSnapshotEnvelope<OpenaipZonesSnapshot> envelope = AisSnapshotEnvelope.fresh(
                snapshot, now.minusSeconds(30), Duration.ofMinutes(30), "weather-ais-openaip");

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.OPENAIP_ZONES)).thenReturn(objectMapper.writeValueAsString(envelope));

        RedisOpenaipFeedReader reader = RedisOpenaipFeedReader.withDependencies(redisProvider, objectMapper, clock);
        DegradedData<List<OpenaipAirspaceItemVm>> result = reader.getOpenaipAirspaces();

        assertThat(result.isLive()).isTrue();
        assertThat(result.data()).hasSize(1);
        assertThat(result.data().getFirst().name()).isEqualTo("VVTS CTR");
        assertThat(result.data().getFirst().geometry()).isNotNull();
        assertThat(result.data().getFirst().geometry().type()).isEqualTo("Polygon");
    }

    @Test
    @DisplayName("Should return STALE_CACHE when OpenAIP snapshot exceeds freshness window")
    void getOpenaipAirspaces_staleCache_returnsStaleCache() throws Exception {
        Instant fetched = Instant.parse("2026-12-13T10:00:00Z");
        Clock clock = Clock.fixed(fetched.plus(Duration.ofMinutes(45)), ZoneOffset.UTC);
        OpenaipZonesSnapshot snapshot = new OpenaipZonesSnapshot(
                1, true, "VN", fetched,
                List.of(new OpenaipZoneSnapshot("oa-1", "VVTS CTR", "CTR", "warning", 0.0, 500.0, null)));
        AisSnapshotEnvelope<OpenaipZonesSnapshot> envelope = AisSnapshotEnvelope.fresh(
                snapshot, fetched, Duration.ofMinutes(30), "weather-ais-openaip");

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.OPENAIP_ZONES)).thenReturn(objectMapper.writeValueAsString(envelope));

        RedisOpenaipFeedReader reader = RedisOpenaipFeedReader.withDependencies(redisProvider, objectMapper, clock);
        DegradedData<List<OpenaipAirspaceItemVm>> result = reader.getOpenaipAirspaces();

        assertThat(result.status()).isEqualTo(DegradedData.Status.STALE_CACHE);
        assertThat(result.isAvailable()).isTrue();
        assertThat(result.data()).hasSize(1);
    }

    @Test
    @DisplayName("Should return UNAVAILABLE when Redis is cold, missing, or throws")
    void getOpenaipAirspaces_unavailableRedis_returnsUnavailable() {
        RedisOpenaipFeedReader reader = RedisOpenaipFeedReader.withDependencies(redisProvider, objectMapper, Clock.systemUTC());

        when(redisProvider.getIfAvailable()).thenReturn(null);
        assertThat(reader.getOpenaipAirspaces().status()).isEqualTo(DegradedData.Status.UNAVAILABLE);

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.OPENAIP_ZONES)).thenReturn(null);
        assertThat(reader.getOpenaipAirspaces().status()).isEqualTo(DegradedData.Status.UNAVAILABLE);

        when(valueOperations.get(AisRedisKeys.OPENAIP_ZONES)).thenThrow(new RuntimeException("Redis timeout"));
        assertThat(reader.getOpenaipAirspaces().status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
    }
}
