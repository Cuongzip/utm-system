package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: ConformanceHysteresisPolicy")
class ConformanceHysteresisPolicyTest {

    private final ConformanceHysteresisPolicy policy = new ConformanceHysteresisPolicy();

    @Test
    @DisplayName("Tightens clear thresholds to 85% after breach and widens during contingency transition")
    void computeThresholds_appliesHysteresisAndTransitionBuffer() {
        var nominal = policy.computeThresholds(15.0, 10.0, new BreachHysteresisState(false, false), false);
        assertThat(nominal.lateralLimitM()).isEqualTo(15.0);
        assertThat(nominal.verticalLimitM()).isEqualTo(10.0);

        var breached = policy.computeThresholds(15.0, 10.0, new BreachHysteresisState(true, true), false);
        assertThat(breached.lateralLimitM()).isEqualTo(12.75);
        assertThat(breached.verticalLimitM()).isEqualTo(8.5);

        var transition = policy.computeThresholds(15.0, 10.0, new BreachHysteresisState(false, false), true);
        assertThat(transition.lateralLimitM()).isEqualTo(60.0);
    }

    @Test
    @DisplayName("Tracks rolling 1-hour excursion rate and 60s recoverable non-conforming timeout")
    void rollingExcursionsAndRecoverableTimeout_enforceSlaBounds() {
        Instant base = Instant.parse("2026-12-14T10:00:00Z");
        ExcursionWindowState window = ExcursionWindowState.empty()
                .record(base.minusSeconds(4000))
                .record(base.minusSeconds(100))
                .record(base.minusSeconds(20));

        var rate = policy.computeRollingExcursionsPerHour(window, base, 3, 1800L);
        assertThat(rate.ratePerHour()).isEqualTo(2.0);
        assertThat(rate.prunedWindow().recentTimestamps()).hasSize(2);
        assertThat(policy.isExcursionRateExceeded(19.0)).isTrue();
        assertThat(policy.isRateBelowMinimum(30L, 90.0)).isTrue();

        ZonedDateTime now = ZonedDateTime.parse("2026-12-14T10:02:00Z");
        assertThat(policy.isRecoverableTimeoutExceeded(
                ConformanceStatus.NON_CONFORMING, true, false, now.minusSeconds(65), now)).isTrue();
        assertThat(policy.isRecoverableTimeoutExceeded(
                ConformanceStatus.NON_CONFORMING, true, false, now.minusSeconds(30), now)).isFalse();
    }
}
