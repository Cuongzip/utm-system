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

    public static final class MutableBatteryRing {
        private final long[] epochSec = new long[BatteryWindowSnapshot.RING_SLOTS];
        private final double[] soc = new double[BatteryWindowSnapshot.RING_SLOTS];
        private volatile long latestEpochSec = Long.MIN_VALUE;
        private volatile long version = 0L;

        public MutableBatteryRing() {
            Arrays.fill(this.epochSec, Long.MIN_VALUE);
        }

        public static MutableBatteryRing fromSnapshot(BatteryWindowSnapshot snapshot) {
            MutableBatteryRing ring = new MutableBatteryRing();
            if (snapshot != null && snapshot.epochSec() != null && snapshot.soc() != null) {
                int len = Math.min(BatteryWindowSnapshot.RING_SLOTS,
                        Math.min(snapshot.epochSec().length, snapshot.soc().length));
                System.arraycopy(snapshot.epochSec(), 0, ring.epochSec, 0, len);
                System.arraycopy(snapshot.soc(), 0, ring.soc, 0, len);
                ring.latestEpochSec = snapshot.latestEpochSec();
            }
            return ring;
        }

        public long[] epochSec() { return epochSec; }
        public double[] soc() { return soc; }
        public long latestEpochSec() { return latestEpochSec; }
        public long version() { return version; }

        public boolean recordSample(long sec, double batteryPct, long windowSeconds) {
            if (latestEpochSec != Long.MIN_VALUE && sec < latestEpochSec - windowSeconds) {
                return false;
            }
            int slot = Math.floorMod(sec, BatteryWindowSnapshot.RING_SLOTS);
            if (sec >= latestEpochSec) {
                if (latestEpochSec == sec && epochSec[slot] == sec && Double.compare(soc[slot], batteryPct) == 0) {
                    return false;
                }
                latestEpochSec = sec;
                epochSec[slot] = sec;
                soc[slot] = batteryPct;
                version++;
                return true;
            }
            if (epochSec[slot] <= sec) {
                if (epochSec[slot] == sec && Double.compare(soc[slot], batteryPct) == 0) {
                    return false;
                }
                epochSec[slot] = sec;
                soc[slot] = batteryPct;
                version++;
                return true;
            }
            return false;
        }

        public void copyFrom(BatteryWindowSnapshot snapshot) {
            Arrays.fill(this.epochSec, Long.MIN_VALUE);
            Arrays.fill(this.soc, 0.0);
            if (snapshot != null && snapshot.epochSec() != null && snapshot.soc() != null) {
                int len = Math.min(BatteryWindowSnapshot.RING_SLOTS,
                        Math.min(snapshot.epochSec().length, snapshot.soc().length));
                System.arraycopy(snapshot.epochSec(), 0, this.epochSec, 0, len);
                System.arraycopy(snapshot.soc(), 0, this.soc, 0, len);
                this.latestEpochSec = snapshot.latestEpochSec();
            } else {
                this.latestEpochSec = Long.MIN_VALUE;
            }
            this.version++;
        }

        public BatteryWindowSnapshot toSnapshot() {
            return new BatteryWindowSnapshot(
                    Arrays.copyOf(epochSec, BatteryWindowSnapshot.RING_SLOTS),
                    Arrays.copyOf(soc, BatteryWindowSnapshot.RING_SLOTS),
                    latestEpochSec);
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

        public boolean hasSamePersistenceState(SensorPersistenceSnapshot other) {
            return other != null
                    && signalWeakMask == other.signalWeakMask
                    && signalWeakLatched == other.signalWeakLatched
                    && gpsDegradedMask == other.gpsDegradedMask
                    && gpsDegradedLatched == other.gpsDegradedLatched;
        }

        public boolean isClean() {
            return signalWeakMask == 0 && !signalWeakLatched && gpsDegradedMask == 0 && !gpsDegradedLatched;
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
