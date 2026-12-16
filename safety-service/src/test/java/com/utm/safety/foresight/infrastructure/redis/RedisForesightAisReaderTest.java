package com.utm.safety.foresight.infrastructure.redis;

import com.utm.contracts.ais.AdsbLiveSnapshot;
import com.utm.contracts.ais.AdsbLiveSnapshot.AdsbAircraftSnapshot;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.MetarFeedSnapshot;
import com.utm.contracts.ais.MetarFeedSnapshot.MetarStationSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.safety.foresight.api.viewmodel.client.AdsbAircraftClientVm;
import com.utm.safety.foresight.api.viewmodel.client.MetarReportClientVm;
import com.utm.starter.config.CommonJacksonConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: RedisForesightAisReader SWR Caching & Fallbacks")
class RedisForesightAisReaderTest {

    private static final Instant BASE = Instant.parse("2026-12-16T08:00:00Z");

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceMillis(long millis) {
            current.updateAndGet(t -> t.plusMillis(millis));
        }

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
            return current.get();
        }
    }

    @Test
    @DisplayName("Caches ADS-B and METAR feeds within 2 s SWR TTL and refreshes after expiry")
    @SuppressWarnings("unchecked")
    void fetchFeeds_cachesWithinSwrWindowAndRefreshesOnExpiry() throws Exception {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);

        String adsbJson = CommonJacksonConfig.SHARED_MAPPER.writeValueAsString(AisSnapshotEnvelope.fresh(
                new AdsbLiveSnapshot(1, BASE, List.of(
                        new AdsbAircraftSnapshot("HEX1", "VN1", 10.77, 106.70, 304.8, null, false))),
                BASE, Duration.ofSeconds(30), "adsb"));
        String metarJson = CommonJacksonConfig.SHARED_MAPPER.writeValueAsString(AisSnapshotEnvelope.fresh(
                new MetarFeedSnapshot(1, BASE, List.of(
                        new MetarStationSnapshot("VVTS", "TSN", 10.818, 106.652, 5.0, 7.0, 180, "VFR"))),
                BASE, Duration.ofSeconds(30), "metar"));
        when(valueOps.get(AisRedisKeys.ADSB_LIVE)).thenReturn(adsbJson);
        when(valueOps.get(AisRedisKeys.WEATHER_METAR)).thenReturn(metarJson);

        MutableClock clock = new MutableClock(BASE);
        RedisForesightAisReader reader = new RedisForesightAisReader(providerOf(template), null, null, clock);

        DegradedData<List<AdsbAircraftClientVm>> adsb1 = reader.fetchAdsbAircraft();
        DegradedData<List<MetarReportClientVm>> metar1 = reader.fetchMetarReports();
        assertThat(adsb1.isLive()).isTrue();
        assertThat(adsb1.data()).hasSize(1);
        assertThat(metar1.isLive()).isTrue();
        assertThat(metar1.data()).hasSize(1);

        clock.advanceMillis(1_500L);
        assertThat(reader.fetchAdsbAircraft().data()).hasSize(1);
        assertThat(reader.fetchMetarReports().data()).hasSize(1);
        verify(valueOps, times(1)).get(AisRedisKeys.ADSB_LIVE);
        verify(valueOps, times(1)).get(AisRedisKeys.WEATHER_METAR);

        clock.advanceMillis(600L);
        reader.fetchAdsbAircraft();
        reader.fetchMetarReports();
        verify(valueOps, times(2)).get(AisRedisKeys.ADSB_LIVE);
        verify(valueOps, times(2)).get(AisRedisKeys.WEATHER_METAR);
    }

    @Test
    @DisplayName("Bypasses LIVE cache early when envelope staleAfter passes and falls back to lastKnownMetar on Redis error")
    @SuppressWarnings("unchecked")
    void fetchFeeds_respectsStaleAfterAndPreservesMetarStaleFallback() throws Exception {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);

        String shortLivedAdsb = CommonJacksonConfig.SHARED_MAPPER.writeValueAsString(AisSnapshotEnvelope.fresh(
                new AdsbLiveSnapshot(1, BASE, List.of(
                        new AdsbAircraftSnapshot("HEX2", "VN2", 10.78, 106.71, null, 1000.0, false))),
                BASE, Duration.ofMillis(800), "adsb"));
        String metarJson = CommonJacksonConfig.SHARED_MAPPER.writeValueAsString(AisSnapshotEnvelope.fresh(
                new MetarFeedSnapshot(1, BASE, List.of(
                        new MetarStationSnapshot("VVTS", "TSN", 10.818, 106.652, 4.0, null, 90, "VFR"))),
                BASE, Duration.ofSeconds(30), "metar"));
        when(valueOps.get(AisRedisKeys.ADSB_LIVE)).thenReturn(shortLivedAdsb);
        when(valueOps.get(AisRedisKeys.WEATHER_METAR))
                .thenReturn(metarJson)
                .thenThrow(new RuntimeException("redis down"));

        MutableClock clock = new MutableClock(BASE);
        RedisForesightAisReader reader = new RedisForesightAisReader(providerOf(template), null, null, clock);

        assertThat(reader.fetchAdsbAircraft().isLive()).isTrue();
        assertThat(reader.fetchMetarReports().isLive()).isTrue();

        clock.advanceMillis(900L);
        DegradedData<List<AdsbAircraftClientVm>> staleAdsb = reader.fetchAdsbAircraft();
        assertThat(staleAdsb.isLive()).isFalse();
        verify(valueOps, times(2)).get(AisRedisKeys.ADSB_LIVE);

        clock.advanceMillis(1_500L);
        DegradedData<List<MetarReportClientVm>> fallbackMetar = reader.fetchMetarReports();
        assertThat(fallbackMetar.isAvailable()).isTrue();
        assertThat(fallbackMetar.isLive()).isFalse();
        assertThat(fallbackMetar.data()).hasSize(1);
    }

    @Test
    @DisplayName("Caches unavailable ADS-B responses within SWR TTL to avoid repeated empty Redis GETs")
    @SuppressWarnings("unchecked")
    void fetchAdsb_cachesUnavailableResponseWithinSwrWindow() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(AisRedisKeys.ADSB_LIVE)).thenReturn(null);

        MutableClock clock = new MutableClock(BASE);
        RedisForesightAisReader reader = new RedisForesightAisReader(providerOf(template), null, null, clock);

        assertThat(reader.fetchAdsbAircraft().isAvailable()).isFalse();
        clock.advanceMillis(1_000L);
        assertThat(reader.fetchAdsbAircraft().isAvailable()).isFalse();
        verify(valueOps, times(1)).get(AisRedisKeys.ADSB_LIVE);
    }

    private static ObjectProvider<StringRedisTemplate> providerOf(StringRedisTemplate template) {
        StaticListableBeanFactory bf = new StaticListableBeanFactory();
        bf.addBean("redisTemplate", template);
        return bf.getBeanProvider(StringRedisTemplate.class);
    }
}
