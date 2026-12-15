package com.utm.telemetrygw.connectivity.domain.policy;

import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class AdaptiveRatePolicy {

    // ASTM F3411-22a NetMinUasLocRefreshFrequencyHz = 1 Hz for active airborne UAS.
    public static final long ASTM_AIRBORNE_MAX_INTERVAL_MS = 1_000L;
    public static final String DIRECT_EMERGENCY_LEASE = "direct:emergency";

    public record ModeSpec(TelemetryMode mode, double rateHz, int intervalMs, String description) {
    }

    public static final class DroneRateLease {
        public final Set<String> activeEmergencyIds = ConcurrentHashMap.newKeySet();
        public boolean flightActive;
        public TelemetryMode manualOverrideMode;
        public TelemetryMode appliedMode;
        public String pendingDowngradeReason;
        public Instant pendingDowngradeEligibleAt;
        public Instant lastUpdatedAt;

        public void clearPendingDowngrade() {
            this.pendingDowngradeReason = null;
            this.pendingDowngradeEligibleAt = null;
        }
    }

    private static final EnumMap<TelemetryMode, ModeSpec> MODE_SPECS = buildModeSpecs();
    private static final List<ModeSpec> ALL_MODE_SPECS = List.copyOf(MODE_SPECS.values());

    public List<ModeSpec> getSupportedModeSpecs() {
        return ALL_MODE_SPECS;
    }

    public ModeSpec specFor(TelemetryMode mode) {
        return MODE_SPECS.getOrDefault(mode != null ? mode : TelemetryMode.NORMAL, MODE_SPECS.get(TelemetryMode.NORMAL));
    }

    public TelemetryMode computeEffectiveMode(DroneRateLease lease) {
        TelemetryMode effective = lease.flightActive ? TelemetryMode.NORMAL : TelemetryMode.IDLE;
        if (!lease.activeEmergencyIds.isEmpty()
                && TelemetryMode.EMERGENCY.getPriority() > effective.getPriority()) {
            effective = TelemetryMode.EMERGENCY;
        }
        if (lease.manualOverrideMode != null
                && lease.manualOverrideMode.getPriority() > effective.getPriority()) {
            effective = lease.manualOverrideMode;
        }
        return effective;
    }

    public long resolveForwardIntervalMs(TelemetryMode mode, long configuredMinIntervalMs) {
        TelemetryMode effective = mode != null ? mode : TelemetryMode.NORMAL;
        long baseIntervalMs = effective.getIntervalMs();
        if (effective == TelemetryMode.EMERGENCY) {
            return baseIntervalMs;
        }
        long floor = Math.max(0L, configuredMinIntervalMs);
        long intervalMs = Math.max(floor, baseIntervalMs);
        if (effective == TelemetryMode.NORMAL || effective == TelemetryMode.ENHANCED) {
            return Math.min(ASTM_AIRBORNE_MAX_INTERVAL_MS, intervalMs);
        }
        return intervalMs;
    }

    public void applyModeTransition(DroneRateLease lease, TelemetryMode targetMode) {
        if (lease == null || targetMode == null) {
            return;
        }
        switch (targetMode) {
            case EMERGENCY -> lease.activeEmergencyIds.add(DIRECT_EMERGENCY_LEASE);
            case ENHANCED -> {
                lease.activeEmergencyIds.remove(DIRECT_EMERGENCY_LEASE);
                lease.manualOverrideMode = TelemetryMode.ENHANCED;
            }
            case NORMAL -> {
                lease.activeEmergencyIds.remove(DIRECT_EMERGENCY_LEASE);
                lease.flightActive = true;
                if (lease.manualOverrideMode == TelemetryMode.ENHANCED) {
                    lease.manualOverrideMode = null;
                }
            }
            case IDLE -> {
                lease.activeEmergencyIds.remove(DIRECT_EMERGENCY_LEASE);
                lease.flightActive = false;
                lease.manualOverrideMode = null;
            }
        }
    }

    public boolean isIdleLeaseExpired(DroneRateLease lease, Instant idleEvictCutoff) {
        return lease != null
                && !lease.flightActive
                && lease.activeEmergencyIds.isEmpty()
                && lease.manualOverrideMode == null
                && lease.pendingDowngradeEligibleAt == null
                && lease.lastUpdatedAt != null
                && lease.lastUpdatedAt.isBefore(idleEvictCutoff);
    }

    private static EnumMap<TelemetryMode, ModeSpec> buildModeSpecs() {
        EnumMap<TelemetryMode, ModeSpec> map = new EnumMap<>(TelemetryMode.class);
        map.put(TelemetryMode.IDLE, new ModeSpec(
                TelemetryMode.IDLE, TelemetryMode.IDLE.getRateHz(),
                TelemetryMode.IDLE.getIntervalMs(), "Stationed / standby heartbeat rate (1 msg / 30s)"));
        map.put(TelemetryMode.NORMAL, new ModeSpec(
                TelemetryMode.NORMAL, TelemetryMode.NORMAL.getRateHz(),
                TelemetryMode.NORMAL.getIntervalMs(), "Nominal cruise flight telemetry rate (1 Hz, ASTM F3411-22a)"));
        map.put(TelemetryMode.ENHANCED, new ModeSpec(
                TelemetryMode.ENHANCED, TelemetryMode.ENHANCED.getRateHz(),
                TelemetryMode.ENHANCED.getIntervalMs(), "Proximity or terminal approach telemetry rate (2 Hz)"));
        map.put(TelemetryMode.EMERGENCY, new ModeSpec(
                TelemetryMode.EMERGENCY, TelemetryMode.EMERGENCY.getRateHz(),
                TelemetryMode.EMERGENCY.getIntervalMs(), "High-frequency incident & blackbox telemetry rate (10 Hz)"));
        return map;
    }
}
