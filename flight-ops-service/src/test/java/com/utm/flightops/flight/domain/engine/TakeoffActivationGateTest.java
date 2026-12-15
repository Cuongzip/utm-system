package com.utm.flightops.flight.domain.engine;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: TakeoffActivationGate")
class TakeoffActivationGateTest {

    private final TakeoffActivationGate gate = new TakeoffActivationGate();

    @Test
    @DisplayName("Checks activation expiry, blocked execution states, drone readiness, and telemetry freshness")
    void readinessChecks_enforcePreTakeoffSafetyGuards() {
        ZonedDateTime now = ZonedDateTime.parse("2026-12-14T10:00:00Z");
        assertThat(gate.isAuthorizationExpired(now.minusSeconds(1), now)).isTrue();
        assertThat(gate.isAuthorizationExpired(now.plusSeconds(60), now)).isFalse();
        assertThat(gate.isExecutionStatusBlocked("PAUSED")).isTrue();
        assertThat(gate.isExecutionStatusBlocked("running")).isFalse();
        assertThat(gate.isDroneStatusBlockedForTakeoff("charging", false)).isTrue();
        assertThat(gate.isDroneStatusBlockedForTakeoff("in_flight", false)).isFalse();
        assertThat(gate.isDroneStatusBlockedForTakeoff("in_flight", true)).isTrue();
        assertThat(gate.isDroneAtDifferentHub("hub-b", "hub-a")).isTrue();
        assertThat(gate.isExternalTelemetryFresh(now.minusSeconds(15), now)).isTrue();
        assertThat(gate.isExternalTelemetryFresh(now.minusSeconds(45), now)).isFalse();
    }

    @Test
    @DisplayName("Computes horizontal route distance and fallback takeoff battery sufficiency via shared math")
    void routeDistanceAndFallbackEnergy_computeUsingSharedMath() {
        List<List<Double>> route = List.of(
                List.of(106.7000, 10.7700, 50.0),
                List.of(106.7000, 10.7800, 50.0));
        double distM = gate.calculateHorizontalRouteDistanceMeters(route);
        assertThat(distM).isBetween(1100.0, 1120.0);

        TakeoffActivationGate.FallbackEnergyCheck ok = gate.evaluateFallbackTakeoffEnergy(
                500.0, 90.0, 100.0, 200.0, 250.0, 12.0, 12.0, 5.0, distM, 60.0, 1.0, 3.0);
        TakeoffActivationGate.FallbackEnergyCheck low = gate.evaluateFallbackTakeoffEnergy(
                500.0, 5.0, 100.0, 200.0, 250.0, 12.0, 12.0, 5.0, 20000.0, 60.0, 2.0, 6.0);

        assertThat(ok.hasSufficientBattery()).isTrue();
        assertThat(low.hasSufficientBattery()).isFalse();
    }
}
