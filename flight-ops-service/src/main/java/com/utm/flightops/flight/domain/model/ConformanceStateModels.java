package com.utm.flightops.flight.domain.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ConformanceStateModels {

    private ConformanceStateModels() {
    }

    public record AltitudeOverrideState(double targetAltitudeM, Instant expiresAt) {
    }

    public record BreachHysteresisState(boolean lateralBreached, boolean verticalBreached) {
    }

    public record ExcursionWindowState(List<Instant> recentTimestamps, int trackedCount) {
        public ExcursionWindowState {
            recentTimestamps = recentTimestamps != null ? List.copyOf(recentTimestamps) : List.of();
        }

        public static ExcursionWindowState empty() {
            return new ExcursionWindowState(List.of(), 0);
        }

        public ExcursionWindowState record(Instant now) {
            List<Instant> next = new ArrayList<>(recentTimestamps);
            next.add(now);
            return new ExcursionWindowState(next, trackedCount + 1);
        }

        public ExcursionWindowState pruneBefore(Instant cutoff) {
            List<Instant> retained = new ArrayList<>(recentTimestamps.size());
            for (Instant ts : recentTimestamps) {
                if (ts != null && !ts.isBefore(cutoff)) {
                    retained.add(ts);
                }
            }
            return new ExcursionWindowState(retained, trackedCount);
        }
    }

    public record RouteFingerprint(long hash1, long hash2, int pointCount, long cruiseAltBits) {
    }

    public record EnuSegment(
            double x1, double y1, double z1,
            double x2, double y2, double z2,
            double dx, double dy, double dz,
            double len2d, double invLen2dSq,
            double minX, double maxX, double minY, double maxY,
            boolean verticalShaft,
            boolean terminalVtolRamp) {
    }

    public record CompiledRoute(
            RouteFingerprint fingerprint,
            double refLat,
            double refLon,
            double metersPerDegLon,
            double defaultAlt,
            double[] ptX,
            double[] ptY,
            double[] ptZ,
            EnuSegment[] segments,
            double[] suffixDist) {
    }

    public record CrossTrackResult(
            double crossTrackDistanceM,
            double verticalErrorM,
            double expectedAltitudeM,
            int matchedSegmentIndex,
            double remainingDistanceM) {
        public CrossTrackResult(double crossTrackDistanceM, double verticalErrorM, double expectedAltitudeM) {
            this(crossTrackDistanceM, verticalErrorM, expectedAltitudeM, -1, 0.0);
        }
    }

    public record ReachedWaypointInfo(int waypointSequence, boolean waitForConfirmation) {
    }

    public record ConformanceTuningConfig(
            long telemetryTimeoutNonConformingSec,
            long telemetryTimeoutContingentSec,
            double minSafeAltitudeM,
            long contingencyTransitionGraceSec,
            long touchdownConfirmSec) {
        public static ConformanceTuningConfig defaults() {
            return new ConformanceTuningConfig(10L, 25L, 25.0, 15L, 4L);
        }
    }

    public record ConformanceFlightState(
            Set<String> reportedEmergencyTypes,
            Integer lastReachedWaypointIndex,
            Double lastKnownBatteryPct,
            AltitudeOverrideState altitudeOverride,
            List<List<Double>> contingencyCorridor,
            Instant contingencyTransitionGraceUntil,
            Integer lastMatchedSegmentIndex,
            BreachHysteresisState breachHysteresis,
            ExcursionWindowState excursionWindow,
            boolean airborneObserved,
            Instant externalTouchdownSince) {

        public ConformanceFlightState {
            reportedEmergencyTypes = reportedEmergencyTypes != null
                    ? Set.copyOf(reportedEmergencyTypes)
                    : Set.of();
            contingencyCorridor = contingencyCorridor != null
                    ? List.copyOf(contingencyCorridor)
                    : null;
        }

        public static ConformanceFlightState empty() {
            return new ConformanceFlightState(
                    Set.of(), null, null, null, null, null, null, null, null, false, null);
        }

        public boolean hasNoState() {
            return reportedEmergencyTypes.isEmpty()
                    && lastReachedWaypointIndex == null
                    && lastKnownBatteryPct == null
                    && altitudeOverride == null
                    && contingencyCorridor == null
                    && contingencyTransitionGraceUntil == null
                    && lastMatchedSegmentIndex == null
                    && breachHysteresis == null
                    && excursionWindow == null
                    && !airborneObserved
                    && externalTouchdownSince == null;
        }

        public ConformanceFlightState withReportedEmergency(String type) {
            Set<String> next = new HashSet<>(reportedEmergencyTypes);
            next.add(type);
            return new ConformanceFlightState(
                    next, lastReachedWaypointIndex, lastKnownBatteryPct, altitudeOverride,
                    contingencyCorridor, contingencyTransitionGraceUntil, lastMatchedSegmentIndex,
                    breachHysteresis, excursionWindow, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withoutReportedEmergencies() {
            return new ConformanceFlightState(
                    Set.of(), lastReachedWaypointIndex, lastKnownBatteryPct, altitudeOverride,
                    contingencyCorridor, contingencyTransitionGraceUntil, lastMatchedSegmentIndex,
                    breachHysteresis, excursionWindow, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withLastReachedWaypointIndex(Integer idx) {
            return new ConformanceFlightState(
                    reportedEmergencyTypes, idx, lastKnownBatteryPct, altitudeOverride,
                    contingencyCorridor, contingencyTransitionGraceUntil, lastMatchedSegmentIndex,
                    breachHysteresis, excursionWindow, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withLastKnownBatteryPct(Double pct) {
            return new ConformanceFlightState(
                    reportedEmergencyTypes, lastReachedWaypointIndex, pct, altitudeOverride,
                    contingencyCorridor, contingencyTransitionGraceUntil, lastMatchedSegmentIndex,
                    breachHysteresis, excursionWindow, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withAltitudeOverride(AltitudeOverrideState override) {
            return new ConformanceFlightState(
                    reportedEmergencyTypes, lastReachedWaypointIndex, lastKnownBatteryPct, override,
                    contingencyCorridor, contingencyTransitionGraceUntil, lastMatchedSegmentIndex,
                    breachHysteresis, excursionWindow, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withContingencyCorridor(
                List<List<Double>> corridor, Instant graceUntil, boolean resetTracking) {
            return new ConformanceFlightState(
                    reportedEmergencyTypes, lastReachedWaypointIndex, lastKnownBatteryPct, altitudeOverride,
                    corridor, graceUntil,
                    resetTracking ? null : lastMatchedSegmentIndex,
                    resetTracking ? null : breachHysteresis,
                    excursionWindow, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withContingencyTransitionGraceUntil(Instant graceUntil) {
            return new ConformanceFlightState(
                    reportedEmergencyTypes, lastReachedWaypointIndex, lastKnownBatteryPct, altitudeOverride,
                    contingencyCorridor, graceUntil, lastMatchedSegmentIndex,
                    breachHysteresis, excursionWindow, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withLastMatchedSegmentIndex(Integer idx) {
            return new ConformanceFlightState(
                    reportedEmergencyTypes, lastReachedWaypointIndex, lastKnownBatteryPct, altitudeOverride,
                    contingencyCorridor, contingencyTransitionGraceUntil, idx,
                    breachHysteresis, excursionWindow, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withBreachHysteresis(BreachHysteresisState state) {
            return new ConformanceFlightState(
                    reportedEmergencyTypes, lastReachedWaypointIndex, lastKnownBatteryPct, altitudeOverride,
                    contingencyCorridor, contingencyTransitionGraceUntil, lastMatchedSegmentIndex,
                    state, excursionWindow, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withExcursionWindow(ExcursionWindowState window) {
            return new ConformanceFlightState(
                    reportedEmergencyTypes, lastReachedWaypointIndex, lastKnownBatteryPct, altitudeOverride,
                    contingencyCorridor, contingencyTransitionGraceUntil, lastMatchedSegmentIndex,
                    breachHysteresis, window, airborneObserved, externalTouchdownSince);
        }

        public ConformanceFlightState withTouchdownState(boolean airborne, Instant touchdownSince) {
            return new ConformanceFlightState(
                    reportedEmergencyTypes, lastReachedWaypointIndex, lastKnownBatteryPct, altitudeOverride,
                    contingencyCorridor, contingencyTransitionGraceUntil, lastMatchedSegmentIndex,
                    breachHysteresis, excursionWindow, airborne, touchdownSince);
        }
    }
}
