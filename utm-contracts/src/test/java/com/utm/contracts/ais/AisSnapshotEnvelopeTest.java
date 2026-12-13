package com.utm.contracts.ais;

import com.utm.contracts.common.DegradedData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Unit Tests: AisSnapshotEnvelope & AisRedisKeys")
class AisSnapshotEnvelopeTest {

    @Test
    @DisplayName("Should build canonical Redis weather key per hub and reject blank hubId")
    void weatherHubKey_buildsCanonicalKeyAndValidatesHubId() {
        assertThat(AisRedisKeys.weatherHubKey("hub-sgn-01"))
                .isEqualTo("utm:ais:weather:hub:hub-sgn-01");
        assertThat(AisRedisKeys.OPENAIP_ZONES).isEqualTo("utm:ais:openaip:zones");
        assertThat(AisRedisKeys.ADSB_LIVE).isEqualTo("utm:ais:adsb:live");
        assertThatThrownBy(() -> AisRedisKeys.weatherHubKey("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("Should map fresh snapshot to LIVE DegradedData")
    void toDegradedData_beforeStaleAfter_returnsLive() {
        Instant captured = Instant.parse("2026-12-13T10:00:00Z");
        WeatherGoNoGoSnapshot payload = new WeatherGoNoGoSnapshot(
                "hub-1", "Hub SGN", "GO", 3.5, 4.2, 180, 10000.0, "VFR", "VVTS", "METAR", List.of());
        AisSnapshotEnvelope<WeatherGoNoGoSnapshot> envelope = AisSnapshotEnvelope.fresh(
                payload, captured, Duration.ofMinutes(5), "weather-ais-redis");

        DegradedData<WeatherGoNoGoSnapshot> result = envelope.toDegradedData(
                captured.plusSeconds(60), "fallback");

        assertThat(result.isLive()).isTrue();
        assertThat(result.isDegraded()).isFalse();
        assertThat(result.isAvailable()).isTrue();
        assertThat(result.data()).isEqualTo(payload);
        assertThat(result.asOf()).isEqualTo(captured);
        assertThat(result.degradedSources()).isEmpty();
    }

    @Test
    @DisplayName("Should map expired snapshot to STALE_CACHE DegradedData with source")
    void toDegradedData_afterStaleAfter_returnsStaleCache() {
        Instant captured = Instant.parse("2026-12-13T10:00:00Z");
        OpenaipZonesSnapshot payload = new OpenaipZonesSnapshot(0, true, "VN", captured, List.of());
        AisSnapshotEnvelope<OpenaipZonesSnapshot> envelope = AisSnapshotEnvelope.fresh(
                payload, captured, Duration.ofMinutes(15), "weather-ais-openaip");

        DegradedData<OpenaipZonesSnapshot> result = envelope.toDegradedData(
                captured.plus(Duration.ofMinutes(20)), "fallback");

        assertThat(result.status()).isEqualTo(DegradedData.Status.STALE_CACHE);
        assertThat(result.isDegraded()).isTrue();
        assertThat(result.isAvailable()).isTrue();
        assertThat(result.data()).isEqualTo(payload);
        assertThat(result.degradedSources()).containsExactly("weather-ais-openaip");
    }

    @Test
    @DisplayName("Should map null payload envelope to UNAVAILABLE DegradedData")
    void toDegradedData_nullPayload_returnsUnavailable() {
        Instant captured = Instant.parse("2026-12-13T10:00:00Z");
        AisSnapshotEnvelope<AdsbLiveSnapshot> envelope = new AisSnapshotEnvelope<>(
                null, captured, captured.plusSeconds(30), null);

        DegradedData<AdsbLiveSnapshot> result = envelope.toDegradedData(captured.plusSeconds(5), "adsb-redis");

        assertThat(result.status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(result.isAvailable()).isFalse();
        assertThat(result.degradedSources()).containsExactly("adsb-redis");
        assertThat(result.data()).isNull();
    }

    @Test
    @DisplayName("Should resolve effective ADS-B altitude preferring meters and converting feet")
    void adsbAircraftSnapshot_effectiveAltitudeM_prefersMetersOrConvertsFeet() {
        AdsbLiveSnapshot.AdsbAircraftSnapshot metersPresent = new AdsbLiveSnapshot.AdsbAircraftSnapshot(
                "abc123", "VN123", 10.77, 106.70, 425.0, 1400.0, false);
        AdsbLiveSnapshot.AdsbAircraftSnapshot feetOnly = new AdsbLiveSnapshot.AdsbAircraftSnapshot(
                "def456", "VN456", 10.77, 106.70, null, 1000.0, false);

        assertThat(metersPresent.effectiveAltitudeM()).isEqualTo(425.0);
        assertThat(feetOnly.effectiveAltitudeM()).isCloseTo(304.8, org.assertj.core.data.Offset.offset(0.01));
    }
}
