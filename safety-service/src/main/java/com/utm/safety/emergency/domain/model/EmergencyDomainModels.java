package com.utm.safety.emergency.domain.model;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public final class EmergencyDomainModels {

    private EmergencyDomainModels() {
    }

    public record ProtocolRule(
            String id,
            EmergencyType emergencyType,
            EmergencySeverity severity,
            ResponseAction responseAction,
            ResponseAction fallbackAction,
            boolean requiresConfirmation,
            int confirmationTimeoutSeconds,
            boolean autoExecuteOnTimeout,
            int priority) {
    }

    public record ComplianceContext(
            String flightId,
            String flightType,
            String flightStatus,
            Double cruisingAltitudeM,
            Double groundRiskBufferM,
            String populationDensityClass,
            String lostC2LinkProcedure) {
    }

    public record DroneEnergyProfile(
            Double batteryCapacityWh,
            Double batteryHealthPct,
            Double hoverPowerW,
            Double cruisePowerW,
            Double cruiseSpeedMs,
            Double windToleranceMs) {
        public static DroneEnergyProfile defaults() {
            return new DroneEnergyProfile(null, null, null, null, null, null);
        }
    }

    public record WindVector(double speedMs, Double directionFromDeg) {
        public static WindVector calm() {
            return new WindVector(0.0, null);
        }
    }

    public record Waypoint3D(double lat, double lon, double alt) {
    }

    public record PhysicsEnergyResult(double requiredPct, double marginPct, boolean feasible) {
    }

    public record DiversionHubCandidate(
            String id,
            double latitude,
            double longitude,
            String status,
            Integer maxSimultaneousDrones,
            Integer occupiedDrones,
            Boolean emiHazardPresent,
            Boolean geometryCompliant) {
    }

    public record RankedDiversionCandidate(
            DiversionHubCandidate hub,
            double distanceMeters,
            double bearingDeg,
            PhysicsEnergyResult energy) {
    }

    public record DiversionRankingResult(
            List<RankedDiversionCandidate> candidates,
            boolean hasCapacityEligible,
            boolean failedBattery) {
    }

    public record BatterySlopeResult(
            double ratePctPerMin,
            double dropPct,
            long elapsedSec,
            double latestBatteryPct) {
    }

    public record BatteryWindowSnapshot(
            long[] epochSec,
            double[] soc,
            long latestEpochSec) {
        public static final int RING_SLOTS = 61;

        public static BatteryWindowSnapshot empty() {
            long[] epochs = new long[RING_SLOTS];
            Arrays.fill(epochs, Long.MIN_VALUE);
            return new BatteryWindowSnapshot(epochs, new double[RING_SLOTS], Long.MIN_VALUE);
        }
    }

    public record SensorPersistenceSnapshot(
            long lastSeenEpochSec,
            int signalWeakMask,
            boolean signalWeakLatched,
            int gpsDegradedMask,
            boolean gpsDegradedLatched) {
        public static SensorPersistenceSnapshot empty() {
            return new SensorPersistenceSnapshot(Long.MIN_VALUE, 0, false, 0, false);
        }
    }

    public record TelemetrySample(
            String droneId,
            String flightId,
            Double latitude,
            Double longitude,
            Double altitudeMsl,
            Double altitudeAgl,
            Double batteryPercentage,
            Double signalStrength,
            Double gpsHdop,
            Integer gpsSatellites,
            Double verticalSpeed,
            String flightMode,
            Instant sampleTime) {
    }

    public record AdsbAircraftPoint(
            String hex,
            String callsign,
            double latitude,
            double longitude,
            Double effectiveAltitudeM,
            Boolean onGround) {
    }

    public record TelemetryAnomalyCandidate(
            String cooldownKey,
            EmergencyType emergencyType,
            EmergencySeverity severity,
            String message,
            Map<String, Object> detectionData,
            String messageKey,
            Map<String, Object> messageParams) {
    }

    public record SensorEvaluationResult(
            SensorPersistenceSnapshot updatedPersistence,
            List<TelemetryAnomalyCandidate> anomalies) {
    }

    public record BatteryDischargeEvaluationResult(
            BatteryWindowSnapshot updatedWindow,
            TelemetryAnomalyCandidate anomaly) {
    }
}
