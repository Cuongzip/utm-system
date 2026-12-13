package com.utm.contracts.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Unit Tests: DegradedData")
class DegradedDataTest {

    @Test
    @DisplayName("Should build LIVE wrapper with empty degraded sources and provided timestamp")
    void live_validPayload_returnsLiveStatus() {
        Instant fixedTime = Instant.parse("2026-12-13T10:00:00Z");
        DegradedData<String> result = DegradedData.live("METAR VVTS 131000Z", fixedTime);

        assertThat(result.status()).isEqualTo(DegradedData.Status.LIVE);
        assertThat(result.data()).isEqualTo("METAR VVTS 131000Z");
        assertThat(result.degradedSources()).isEmpty();
        assertThat(result.asOf()).isEqualTo(fixedTime);
        assertThat(result.isLive()).isTrue();
        assertThat(result.isDegraded()).isFalse();
        assertThat(result.isAvailable()).isTrue();
    }

    @Test
    @DisplayName("Should build STALE_CACHE wrapper with defensive immutable copy of sources")
    void staleCache_mutableSourceList_preservesImmutableCopy() {
        List<String> mutable = new ArrayList<>();
        mutable.add("open-meteo");
        Instant fixedTime = Instant.parse("2026-12-13T09:55:00Z");

        DegradedData<Integer> result = DegradedData.staleCache(42, mutable, fixedTime);
        mutable.add("adsb-feed");

        assertThat(result.status()).isEqualTo(DegradedData.Status.STALE_CACHE);
        assertThat(result.data()).isEqualTo(42);
        assertThat(result.degradedSources()).containsExactly("open-meteo");
        assertThat(result.asOf()).isEqualTo(fixedTime);
        assertThat(result.isLive()).isFalse();
        assertThat(result.isDegraded()).isTrue();
        assertThat(result.isAvailable()).isTrue();
        assertThatThrownBy(() -> result.degradedSources().add("other"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("Should build UNAVAILABLE wrapper with null data and degraded source")
    void unavailable_singleSource_returnsUnavailableStatus() {
        DegradedData<String> result = DegradedData.unavailable("external-ais-ai-service");

        assertThat(result.status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(result.data()).isNull();
        assertThat(result.degradedSources()).containsExactly("external-ais-ai-service");
        assertThat(result.asOf()).isNotNull();
        assertThat(result.isLive()).isFalse();
        assertThat(result.isDegraded()).isTrue();
        assertThat(result.isAvailable()).isFalse();
    }

    @Test
    @DisplayName("Should reject null status in canonical constructor")
    void constructor_nullStatus_throwsNullPointerException() {
        assertThatThrownBy(() -> new DegradedData<>(null, "payload", List.of(), Instant.now()))
                .isInstanceOf(NullPointerException.class);
    }
}
