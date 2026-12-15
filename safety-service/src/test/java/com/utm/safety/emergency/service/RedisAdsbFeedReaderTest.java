package com.utm.safety.emergency.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.ais.AdsbLiveSnapshot;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.api.viewmodel.client.AdsbAircraftBriefVm;
import com.utm.safety.emergency.infrastructure.redis.RedisAdsbFeedReader;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: RedisAdsbFeedReader")
class RedisAdsbFeedReaderTest {

    @Mock
    private ObjectProvider<StringRedisTemplate> redisProvider;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;

    @Test
    @DisplayName("Should return LIVE aircraft list when fresh ADS-B snapshot exists in Redis")
    void getLiveAircraft_freshSnapshot_returnsLive() throws Exception {
        Instant now = Instant.parse("2026-12-13T10:00:10Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        AdsbLiveSnapshot snapshot = new AdsbLiveSnapshot(
                1,
                now.minusSeconds(5),
                List.of(new AdsbLiveSnapshot.AdsbAircraftSnapshot("888123", "HVN214", 10.77, 106.70, 90.0, null, false)));
        AisSnapshotEnvelope<AdsbLiveSnapshot> envelope = AisSnapshotEnvelope.fresh(
                snapshot, now.minusSeconds(5), Duration.ofSeconds(30), "weather-ais-adsb-redis");

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.ADSB_LIVE)).thenReturn(objectMapper.writeValueAsString(envelope));

        RedisAdsbFeedReader reader = new RedisAdsbFeedReader(redisProvider, EmergencyTestAssembler.providerOf(objectMapper), clock);
        DegradedData<List<AdsbAircraftBriefVm>> result = reader.getLiveAircraft();

        assertThat(result.isLive()).isTrue();
        assertThat(result.data()).hasSize(1);
        assertThat(result.data().getFirst().callsign()).isEqualTo("HVN214");
    }

    @Test
    @DisplayName("Should return STALE_CACHE when ADS-B snapshot exceeds freshness window")
    void getLiveAircraft_staleSnapshot_returnsStaleCache() throws Exception {
        Instant fetched = Instant.parse("2026-12-13T10:00:00Z");
        Clock clock = Clock.fixed(fetched.plusSeconds(45), ZoneOffset.UTC);
        AdsbLiveSnapshot snapshot = new AdsbLiveSnapshot(
                1,
                fetched,
                List.of(new AdsbLiveSnapshot.AdsbAircraftSnapshot("888123", "HVN214", 10.77, 106.70, 90.0, null, false)));
        AisSnapshotEnvelope<AdsbLiveSnapshot> envelope = AisSnapshotEnvelope.fresh(
                snapshot, fetched, Duration.ofSeconds(30), "weather-ais-adsb-redis");

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.ADSB_LIVE)).thenReturn(objectMapper.writeValueAsString(envelope));

        RedisAdsbFeedReader reader = new RedisAdsbFeedReader(redisProvider, EmergencyTestAssembler.providerOf(objectMapper), clock);
        DegradedData<List<AdsbAircraftBriefVm>> result = reader.getLiveAircraft();

        assertThat(result.status()).isEqualTo(DegradedData.Status.STALE_CACHE);
        assertThat(result.isAvailable()).isTrue();
        assertThat(result.data()).hasSize(1);
    }

    @Test
    @DisplayName("Should return UNAVAILABLE when Redis is cold, missing, or throws")
    void getLiveAircraft_unavailableRedis_returnsUnavailable() {
        RedisAdsbFeedReader reader = new RedisAdsbFeedReader(redisProvider, EmergencyTestAssembler.providerOf(objectMapper), Clock.systemUTC());

        when(redisProvider.getIfAvailable()).thenReturn(null);
        assertThat(reader.getLiveAircraft().status()).isEqualTo(DegradedData.Status.UNAVAILABLE);

        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(AisRedisKeys.ADSB_LIVE)).thenReturn(null);
        assertThat(reader.getLiveAircraft().status()).isEqualTo(DegradedData.Status.UNAVAILABLE);

        when(valueOperations.get(AisRedisKeys.ADSB_LIVE)).thenThrow(new RuntimeException("Redis down"));
        assertThat(reader.getLiveAircraft().status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
    }
}
