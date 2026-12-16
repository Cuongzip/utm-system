package com.utm.registry.airspace.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.starter.config.CommonJacksonConfig;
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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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

    @Test
    @DisplayName("Parses OpenAIP payload in a single pass without convertValue and tolerates non-polygon geometries")
    void getOpenaipAirspaces_singlePassAndLenientGeometry_skipsConvertValue() throws Exception {
        Instant now = Instant.parse("2026-12-16T12:00:00Z");
        ObjectMapper spyMapper = spy(CommonJacksonConfig.createObjectMapper());
        String payload = """
                {
                  "data": {
                    "count": 4,
                    "enabled": true,
                    "country": "VN",
                    "airspaces": [
                      {"id":"oa-1","name":"Valid CTR","type":"CTR","severity":"warning","lowerLimitM":0,"upperLimitM":500,
                       "geometry":{"type":"Polygon","bbox":[106,10,107,11],"coordinates":[[[106.6,10.7],[106.7,10.7],[106.7,10.8],[106.6,10.7]]]}},
                      {"id":"oa-2","name":"Point Zone","type":"DANGER","severity":"critical","lowerLimitM":0,"upperLimitM":300,
                       "geometry":{"type":"Point","coordinates":[106.6,10.7]}},
                      {"id":"oa-3","name":"Multi Zone","type":"RESTRICTED","severity":"warning",
                       "geometry":{"type":"MultiPolygon","coordinates":[[[[106.6,10.7]]]]}},
                      {"id":"oa-4","name":"Null Geom","type":"CTR","geometry":null}
                    ]
                  },
                  "fetchedAt": "2026-12-16T11:55:00Z",
                  "staleAfter": "2026-12-16T12:25:00Z",
                  "source": "weather-ais-openaip"
                }
                """;
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.OPENAIP_ZONES)).thenReturn(payload);

        RedisOpenaipFeedReader reader = RedisOpenaipFeedReader.withDependencies(
                redisProvider, spyMapper, Clock.fixed(now, ZoneOffset.UTC));
        DegradedData<List<OpenaipAirspaceItemVm>> result = reader.getOpenaipAirspaces();

        assertThat(result.isLive()).isTrue();
        assertThat(result.data()).hasSize(4);
        assertThat(result.data().get(0).geometry()).isNotNull();
        assertThat(result.data().get(0).geometry().coordinates()).hasSize(1);
        assertThat(result.data().get(1).geometry()).isNull();
        assertThat(result.data().get(2).geometry()).isNull();
        assertThat(result.data().get(3).geometry()).isNull();
        verify(spyMapper, never()).convertValue(any(), org.mockito.ArgumentMatchers.<Class<?>>any());
    }

    @Test
    @DisplayName("Caches parsed OpenAIP list within TTL and skips re-parsing when Redis payload hash is unchanged")
    void getOpenaipAirspaces_ttlAndPayloadHashCache_reusesParsedList() throws Exception {
        Instant t0 = Instant.parse("2026-12-16T12:00:00Z");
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
        OpenaipZonesSnapshot snap1 = new OpenaipZonesSnapshot(
                1, true, "VN", t0,
                List.of(new OpenaipZoneSnapshot("oa-1", "CTR 1", "CTR", "warning", 0.0, 500.0, null)));
        OpenaipZonesSnapshot snap2 = new OpenaipZonesSnapshot(
                1, true, "VN", t0.plusSeconds(20),
                List.of(new OpenaipZoneSnapshot("oa-2", "CTR 2", "CTR", "warning", 0.0, 600.0, null)));
        String json1 = objectMapper.writeValueAsString(
                AisSnapshotEnvelope.fresh(snap1, t0, Duration.ofMinutes(30), "weather-ais-openaip"));
        String json2 = objectMapper.writeValueAsString(
                AisSnapshotEnvelope.fresh(snap2, t0.plusSeconds(20), Duration.ofMinutes(30), "weather-ais-openaip"));

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.OPENAIP_ZONES))
                .thenReturn(json1)
                .thenReturn(json1)
                .thenReturn(json2);

        RedisOpenaipFeedReader reader = RedisOpenaipFeedReader.withDependencies(redisProvider, objectMapper, mutableClock);
        DegradedData<List<OpenaipAirspaceItemVm>> r1 = reader.getOpenaipAirspaces();
        nowRef.set(t0.plusSeconds(3));
        DegradedData<List<OpenaipAirspaceItemVm>> r2 = reader.getOpenaipAirspaces();
        assertThat(r2.data()).isSameAs(r1.data());
        verify(valueOperations, times(1)).get(AisRedisKeys.OPENAIP_ZONES);

        nowRef.set(t0.plusSeconds(10));
        DegradedData<List<OpenaipAirspaceItemVm>> r3 = reader.getOpenaipAirspaces();
        assertThat(r3.data()).isSameAs(r1.data());
        verify(valueOperations, times(2)).get(AisRedisKeys.OPENAIP_ZONES);

        nowRef.set(t0.plusSeconds(20));
        DegradedData<List<OpenaipAirspaceItemVm>> r4 = reader.getOpenaipAirspaces();
        assertThat(r4.data()).extracting(OpenaipAirspaceItemVm::id).containsExactly("oa-2");
        verify(valueOperations, times(3)).get(AisRedisKeys.OPENAIP_ZONES);
    }
}
