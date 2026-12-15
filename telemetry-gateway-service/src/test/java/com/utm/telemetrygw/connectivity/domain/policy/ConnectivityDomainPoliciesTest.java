package com.utm.telemetrygw.connectivity.domain.policy;

import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Unit Tests: Connectivity Pure-Java Domain Policies")
class ConnectivityDomainPoliciesTest {

    private final MavlinkMissionGeometryPolicy geometryPolicy = new MavlinkMissionGeometryPolicy();
    private final AdaptiveRatePolicy adaptiveRatePolicy = new AdaptiveRatePolicy();
    private final CommandPriorityPolicy commandPriorityPolicy = new CommandPriorityPolicy();

    @Test
    @DisplayName("MavlinkMissionGeometryPolicy computes descent-safe approach speed and deceleration lead distance")
    void geometryPolicy_descentSpeedAndDecelLead_boundedByPx4Limits() {
        double safeSpeed = geometryPolicy.computeDescentSafeLegSpeed(
                10.7769, 106.7009, 80.0,
                10.7787, 106.7009, 20.0,
                15.0);
        assertThat(safeSpeed).isGreaterThanOrEqualTo(MavlinkMissionGeometryPolicy.MIN_APPROACH_SPEED_MS);
        assertThat(safeSpeed).isLessThan(15.0);

        double leadM = geometryPolicy.computeDecelLeadMeters(15.0, 4.5);
        assertThat(leadM).isBetween(
                MavlinkMissionGeometryPolicy.MIN_DECEL_LEAD_M,
                MavlinkMissionGeometryPolicy.MAX_DECEL_LEAD_M);

        List<double[]> normalized = geometryPolicy.normalizeExplicitPadWaypoints(
                List.of(new double[]{10.7769, 106.7009, 60.0}),
                10.7850, 106.7350, 60.0);
        assertThat(normalized.getLast()[0]).isCloseTo(10.7850, within(1e-6));
        assertThat(normalized.getLast()[1]).isCloseTo(106.7350, within(1e-6));
        assertThat(normalized.getLast()[2]).isZero();
    }

    @Test
    @DisplayName("AdaptiveRatePolicy enforces ASTM F3411-22a airborne ceiling and lease arbitration precedence")
    void adaptiveRatePolicy_arbitratesLeasesAndAstmIntervals() {
        AdaptiveRatePolicy.DroneRateLease lease = new AdaptiveRatePolicy.DroneRateLease();
        assertThat(adaptiveRatePolicy.computeEffectiveMode(lease)).isEqualTo(TelemetryMode.IDLE);

        adaptiveRatePolicy.applyModeTransition(lease, TelemetryMode.NORMAL);
        assertThat(adaptiveRatePolicy.computeEffectiveMode(lease)).isEqualTo(TelemetryMode.NORMAL);

        adaptiveRatePolicy.applyModeTransition(lease, TelemetryMode.EMERGENCY);
        lease.manualOverrideMode = TelemetryMode.IDLE;
        assertThat(adaptiveRatePolicy.computeEffectiveMode(lease)).isEqualTo(TelemetryMode.EMERGENCY);

        adaptiveRatePolicy.applyModeTransition(lease, TelemetryMode.IDLE);
        lease.lastUpdatedAt = Instant.parse("2026-12-14T08:00:00Z");
        assertThat(adaptiveRatePolicy.isIdleLeaseExpired(lease, Instant.parse("2026-12-14T09:00:00Z"))).isTrue();

        assertThat(adaptiveRatePolicy.resolveForwardIntervalMs(TelemetryMode.NORMAL, 2500L)).isEqualTo(1_000L);
        assertThat(adaptiveRatePolicy.resolveForwardIntervalMs(TelemetryMode.EMERGENCY, 2500L)).isEqualTo(100L);
    }

    @Test
    @DisplayName("CommandPriorityPolicy and CryptoDigestPolicy resolve tiers, MAVLink mission timeouts, and SHA-256 digests")
    void commandPriorityAndCryptoPolicies_produceDeterministicOutputs() {
        assertThat(commandPriorityPolicy.resolvePriority(null, "emergency_stop")).isZero();
        assertThat(commandPriorityPolicy.resolvePriority(null, "rtl")).isEqualTo(1);
        assertThat(commandPriorityPolicy.resolvePriority(null, "takeoff")).isEqualTo(2);
        assertThat(commandPriorityPolicy.resolvePriority(null, "configure")).isEqualTo(3);

        assertThat(commandPriorityPolicy.effectiveTimeoutMs(1000, "mavlink", "rtl", null))
                .isEqualTo(CommandPriorityPolicy.MAVLINK_MISSION_MIN_TIMEOUT_MS);
        assertThat(commandPriorityPolicy.effectiveTimeoutMs(1000, "websocket", "rtl", null))
                .isEqualTo(1000L);

        String rawKey = CryptoDigestPolicy.generateRawApiKey();
        assertThat(rawKey).startsWith("utm_live_").hasSize(41);
        assertThat(CryptoDigestPolicy.sha256Hex(rawKey)).hasSize(64).matches("[0-9a-f]+");
        assertThat(CryptoDigestPolicy.sha256HexUpper("test".getBytes())).hasSize(64).matches("[0-9A-F]+");
    }
}
