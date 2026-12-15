package com.utm.safety.conflict.domain.policy;

import com.utm.safety.conflict.domain.model.AcasVerticalPlan;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.model.CpaResult;
import com.utm.safety.conflict.domain.model.FlightCandidate;
import com.utm.safety.conflict.domain.model.PairSeparationAssessment;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.model.StrategicConflictMatch;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import com.utm.starter.math.GeoMath;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

public class LiveSeparationEvaluator {

    public static final double METERS_PER_DEGREE_CONSERVATIVE = 110_574.0;
    public static final double MAX_SUM_HORIZ_PADDING_M = 60.0;
    private static final double MAX_SUM_VERT_PADDING_M = 20.0;
    private static final double SHORT_RANGE_ENU_MAX_M = 50_000.0;
    private static final Set<String> TERMINAL_FLIGHT_STATUSES = Set.of(
            "completed", "cancelled", "aborted", "rejected", "emergency_landing");

    private final Trajectory4DEngine trajectory4DEngine;
    private final SeraPriorityPolicy seraPriorityPolicy;
    private final AcasVerticalCoordinator acasVerticalCoordinator;

    public LiveSeparationEvaluator(Trajectory4DEngine trajectory4DEngine, SeraPriorityPolicy seraPriorityPolicy) {
        this(trajectory4DEngine, seraPriorityPolicy, new AcasVerticalCoordinator());
    }

    public LiveSeparationEvaluator(
            Trajectory4DEngine trajectory4DEngine,
            SeraPriorityPolicy seraPriorityPolicy,
            AcasVerticalCoordinator acasVerticalCoordinator) {
        this.trajectory4DEngine = trajectory4DEngine != null ? trajectory4DEngine : new Trajectory4DEngine();
        this.seraPriorityPolicy = seraPriorityPolicy != null ? seraPriorityPolicy : new SeraPriorityPolicy();
        this.acasVerticalCoordinator = acasVerticalCoordinator != null
                ? acasVerticalCoordinator : new AcasVerticalCoordinator();
    }

    public PairSeparationAssessment assessPair(
            TelemetrySample t1,
            TelemetrySample t2,
            SeparationThresholds thresholds) {
        double alt1 = resolveDouble(t1.effectiveAltitudeM(), 0.0);
        double alt2 = resolveDouble(t2.effectiveAltitudeM(), 0.0);
        double distVert = Math.abs(alt1 - alt2);
        double sumHorizPaddingM = computeSumHorizontalPadding(t1, t2, thresholds.sumHorizZScore());
        double sumVertPaddingM = computeSumVerticalPadding(t1, t2, thresholds.sumVertZScore());
        double effHorizM = thresholds.horizontalThresholdM() + sumHorizPaddingM;
        double effVertM = thresholds.verticalThresholdM() + sumVertPaddingM;

        CpaResult cpa = calculateCpa(t1, t2, effHorizM, effVertM, thresholds);
        double distHoriz = cpa.currentDistance();

        boolean separationLoss = (distHoriz < effHorizM) && (distVert < effVertM);
        boolean predictedLoss = cpa.wellClearBreachPredicted()
                && (cpa.wellClearEntrySec() > 0.0 || cpa.tcpa() > 0.0)
                && (distHoriz < thresholds.predictedMaxDistanceM());
        boolean immediateNmac = isImmediateNmac(distHoriz, distVert, thresholds);
        boolean imminentAcasRa = isImminentAcasRa(distHoriz, distVert, cpa, thresholds);
        ConflictSeverity severity = determinePairSeverity(distHoriz, distVert, predictedLoss, cpa, thresholds);

        double midLat = 0.5 * (t1.latitude() + t2.latitude());
        double midLon = 0.5 * (t1.longitude() + t2.longitude());
        double midAlt = 0.5 * (alt1 + alt2);
        int timeToConflictSec = Math.max(0, (int) Math.round(cpa.tcpa()));

        boolean horizontallyClear = distHoriz > (effHorizM + 50.0)
                && (!cpa.wellClearBreachPredicted()
                        && (cpa.horizTcpa() <= 0.0 || cpa.horizDcpa() >= effHorizM));
        boolean verticallyClear = distVert >= (effVertM + 10.0)
                && (!cpa.wellClearBreachPredicted()
                        && (cpa.tcpa() <= 0.0 || cpa.projectedVertDist() >= effVertM));

        return new PairSeparationAssessment(
                distHoriz, distVert, sumHorizPaddingM, sumVertPaddingM, cpa,
                separationLoss, predictedLoss, immediateNmac, imminentAcasRa, severity,
                midLat, midLon, midAlt, timeToConflictSec, horizontallyClear, verticallyClear);
    }

    public StrategicConflictMatch.StrategicEvaluation evaluateStrategicTrajectories(
            List<Trajectory4DEngine.Waypoint3D> candidateWaypoints,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            Double speedMpsRaw,
            String excludeFlightId,
            Double candidateCorridorRaw,
            Double candidateAltBufRaw,
            Integer candidatePriorityRaw,
            Boolean candidateSpecialOp,
            Instant candidateSubmittedAt,
            List<FlightCandidate> existingFlights,
            SeparationThresholds thresholds) {
        if (candidateWaypoints == null || candidateWaypoints.size() < 2) {
            return new StrategicConflictMatch.StrategicEvaluation(
                    true, 0, List.of(), List.of(),
                    "Trajectory clear (insufficient waypoints for 4D comparison)");
        }

        double speedMps = (speedMpsRaw != null && speedMpsRaw > 0.5) ? speedMpsRaw : 15.0;
        double candidateDist = polylineDistanceMeters(candidateWaypoints);
        ZonedDateTime reqStartZdt = scheduledDeparture != null ? scheduledDeparture : ZonedDateTime.now(ZoneOffset.UTC);
        ZonedDateTime reqEndZdt = (scheduledArrival != null && scheduledArrival.isAfter(reqStartZdt))
                ? scheduledArrival
                : reqStartZdt.plusSeconds(Math.max(60L, (long) Math.ceil(candidateDist / speedMps)));
        Instant reqStart = reqStartZdt.toInstant();
        Instant reqEnd = reqEndZdt.toInstant();

        double candidateCorridor = candidateCorridorRaw != null && candidateCorridorRaw > 0 ? candidateCorridorRaw : 15.0;
        double candidateAltBuf = candidateAltBufRaw != null && candidateAltBufRaw > 0 ? candidateAltBufRaw : 10.0;

        Trajectory4DEngine.Trajectory4D candidateTraj = new Trajectory4DEngine.Trajectory4D(
                excludeFlightId, candidateWaypoints, reqStart, reqEnd, candidateCorridor, candidateAltBuf);
        Trajectory4DEngine.SeparationThresholds engineThresholds = new Trajectory4DEngine.SeparationThresholds(
                thresholds.horizontalThresholdM(),
                thresholds.verticalThresholdM(),
                thresholds.criticalHorizontalM(),
                thresholds.criticalVerticalM());

        List<StrategicConflictMatch> conflicts = new ArrayList<>();
        List<String> preemptedFlightIds = new ArrayList<>();
        int evaluatedCount = 0;

        for (FlightCandidate other : existingFlights) {
            if (other == null || other.id() == null) {
                continue;
            }
            if (excludeFlightId != null && excludeFlightId.equals(other.id())) {
                continue;
            }
            if (other.status() != null
                    && TERMINAL_FLIGHT_STATUSES.contains(other.status().trim().toLowerCase(Locale.ROOT))) {
                continue;
            }
            Instant otherStart = other.scheduledDeparture() != null ? other.scheduledDeparture() : reqStart;
            Instant knownOtherEnd = (other.scheduledArrival() != null && other.scheduledArrival().isAfter(otherStart))
                    ? other.scheduledArrival()
                    : null;
            if (knownOtherEnd != null && !hasTimeOverlap(reqStart, reqEnd, otherStart, knownOtherEnd)) {
                continue;
            }
            List<Trajectory4DEngine.Waypoint3D> otherPoints = other.effectiveWaypoints();
            if (otherPoints.size() < 2) {
                continue;
            }
            Instant otherEnd = knownOtherEnd != null
                    ? knownOtherEnd
                    : otherStart.plusSeconds(Math.max(60L, (long) Math.ceil(polylineDistanceMeters(otherPoints) / 15.0)));
            if (!hasTimeOverlap(reqStart, reqEnd, otherStart, otherEnd)) {
                continue;
            }

            double otherCorridor = other.corridorRadiusM() != null && other.corridorRadiusM() > 0
                    ? other.corridorRadiusM() : 15.0;
            double otherAltBuf = other.altitudeBufferM() != null && other.altitudeBufferM() > 0
                    ? other.altitudeBufferM() : 10.0;
            double effectiveHorizM = Math.max(thresholds.horizontalThresholdM(), candidateCorridor + otherCorridor);
            double effectiveVertM = Math.max(thresholds.verticalThresholdM(), candidateAltBuf + otherAltBuf);

            SeraPriorityPolicy.StrategicArbitration arb = seraPriorityPolicy.arbitrateStrategicPriority(
                    candidatePriorityRaw, candidateSpecialOp, candidateSubmittedAt, other);
            evaluatedCount++;

            Trajectory4DEngine.Trajectory4D otherTraj = new Trajectory4DEngine.Trajectory4D(
                    other.id(), otherPoints, otherStart, otherEnd, otherCorridor, otherAltBuf);
            Optional<Trajectory4DEngine.TrajectoryConflict> matchOpt =
                    trajectory4DEngine.evaluatePair(candidateTraj, otherTraj, engineThresholds);
            if (matchOpt.isPresent()) {
                Trajectory4DEngine.TrajectoryConflict match = matchOpt.get();
                ConflictSeverity sev = determineSeverity(
                        match.horizontalDistanceM(), match.verticalDistanceM(), thresholds);
                ZonedDateTime sampleTime = match.conflictTime().atZone(reqStartZdt.getZone());
                String reason = String.format(Locale.US,
                        "Predicted 4D Volume4D overlap with %s at %s (horiz=%.1fm < %.0fm, vert=%.1fm < %.0fm; %s)",
                        other.flightNumber() != null ? other.flightNumber() : other.id(),
                        sampleTime, match.horizontalDistanceM(), effectiveHorizM,
                        match.verticalDistanceM(), effectiveVertM, arb.arbitration());
                conflicts.add(new StrategicConflictMatch(
                        other.id(), other.flightNumber(),
                        match.horizontalDistanceM(), match.verticalDistanceM(),
                        match.conflictTime(), match.midLat(), match.midLon(), match.midAltitudeM(),
                        sev, reason, arb.blocking(), arb.arbitration(),
                        arb.candidatePriority(), arb.existingPriority()));
                if (!arb.blocking()) {
                    preemptedFlightIds.add(other.id());
                }
            }
        }

        long blockingCount = conflicts.stream().filter(StrategicConflictMatch::blocking).count();
        boolean clear = blockingCount == 0L;
        String recommendation;
        if (clear && preemptedFlightIds.isEmpty()) {
            recommendation = "4D trajectory is clear of all scheduled and active flights.";
        } else if (clear) {
            recommendation = String.format(Locale.US,
                    "4D trajectory cleared with priority preemption over %d lower-priority flight(s).",
                    preemptedFlightIds.size());
        } else {
            recommendation = String.format(Locale.US,
                    "Detected %d blocking strategic 4D conflict(s). Recommend delaying departure by +180s or adjusting cruising altitude by +40m.",
                    blockingCount);
        }
        return new StrategicConflictMatch.StrategicEvaluation(
                clear, evaluatedCount, conflicts, preemptedFlightIds, recommendation);
    }

    public AcasVerticalPlan computeCoordinatedVerticalPlan(
            String flightAId, String flightALabel, String droneAId, double altA,
            String flightBId, String flightBLabel, String droneBId, double altB,
            SeraPriorityPolicy.Decision sera, CpaResult cpa, double criticalVerticalM) {
        return acasVerticalCoordinator.computeCoordinatedVerticalPlan(
                flightAId, flightALabel, droneAId, altA,
                flightBId, flightBLabel, droneBId, altB,
                sera, cpa, criticalVerticalM);
    }

    public boolean isGroundOrTerminalPadPhase(TelemetrySample telemetry) {
        if (telemetry == null) {
            return true;
        }
        Double alt = telemetry.effectiveAltitudeM();
        if (alt != null && alt <= 5.0) {
            return true;
        }
        String mode = telemetry.flightMode() != null ? telemetry.flightMode().trim().toUpperCase(Locale.ROOT) : "";
        if ("LANDED".equals(mode) || "EMERGENCY_STOP".equals(mode) || "IDLE".equals(mode)) {
            return true;
        }
        return ("TAKEOFF".equals(mode) || "LANDING".equals(mode)) && alt != null && alt <= 20.0;
    }

    public boolean isAuthorizedTerminalVerticalPhase(FlightCandidate flight, TelemetrySample telemetry) {
        if (telemetry == null || telemetry.latitude() == null || telemetry.longitude() == null) {
            return false;
        }
        String mode = telemetry.flightMode() != null ? telemetry.flightMode().trim().toUpperCase(Locale.ROOT) : "";
        boolean isVerticalMode = "TAKEOFF".equals(mode) || "LANDING".equals(mode) || "RTL".equals(mode)
                || "DIVERT".equals(mode) || "LANDED".equals(mode)
                || (telemetry.effectiveAltitudeM() != null && telemetry.effectiveAltitudeM() <= 2.0);
        if (!isVerticalMode) {
            return false;
        }
        if (flight == null || flight.plannedWaypoints().isEmpty()) {
            return true;
        }
        Trajectory4DEngine.Waypoint3D dep = flight.plannedWaypoints().getFirst();
        Trajectory4DEngine.Waypoint3D arr = flight.plannedWaypoints().getLast();
        double distDep = GeoMath.haversineMeters(telemetry.latitude(), telemetry.longitude(), dep.lat(), dep.lon());
        double distArr = GeoMath.haversineMeters(telemetry.latitude(), telemetry.longitude(), arr.lat(), arr.lon());
        return distDep <= 180.0 || distArr <= 180.0;
    }

    public boolean isLiveSeparationSafeForResume(TelemetrySample selfTel, TelemetrySample partnerTel) {
        return CpaCylinderSolver.isLiveSeparationSafeForResume(selfTel, partnerTel);
    }

    public boolean pointsWithinHorizontalAabb(double lat1, double lon1, double lat2, double lon2, double maxDistM) {
        double latPadDeg = (maxDistM / METERS_PER_DEGREE_CONSERVATIVE) + 1e-6;
        if (Math.abs(lat1 - lat2) > latPadDeg) {
            return false;
        }
        double maxAbsLat = Math.max(Math.abs(lat1), Math.abs(lat2));
        if (maxAbsLat >= 89.0) {
            return true;
        }
        double dLon = Math.abs(GeoMath.normalizeLongitudeDelta(lon1 - lon2));
        double lonPadDeg = (maxDistM / (METERS_PER_DEGREE_CONSERVATIVE * Math.max(0.01, Math.cos(Math.toRadians(maxAbsLat))))) + 1e-6;
        return dLon <= lonPadDeg;
    }

    public ConflictSeverity determineSeverity(double distHoriz, double distVert, SeparationThresholds t) {
        if (distHoriz < t.criticalHorizontalM() && distVert < t.criticalVerticalM()) {
            return ConflictSeverity.CRITICAL;
        }
        if (distHoriz < (t.criticalHorizontalM() + 50.0) && distVert < (t.criticalVerticalM() + 10.0)) {
            return ConflictSeverity.HIGH;
        }
        if (distHoriz < t.horizontalThresholdM() && distVert < t.verticalThresholdM()) {
            return ConflictSeverity.MEDIUM;
        }
        return ConflictSeverity.LOW;
    }

    public ConflictType determineConflictType(Double heading1, Double heading2) {
        if (heading1 == null || heading2 == null) {
            return ConflictType.SEPARATION_MINIMUM;
        }
        double diff = Math.abs(heading1 - heading2) % 360.0;
        if (diff > 180.0) {
            diff = 360.0 - diff;
        }
        if (diff >= 140.0) {
            return ConflictType.HEAD_ON;
        }
        if (diff >= 45.0) {
            return ConflictType.CONVERGENCE;
        }
        return ConflictType.SEPARATION_MINIMUM;
    }

    public String canonicalPairKey(String flightA, String flightB) {
        String a = flightA.trim();
        String b = flightB.trim();
        return a.compareTo(b) <= 0 ? a + "::" + b : b + "::" + a;
    }

    public boolean isAlertableSeverity(ConflictSeverity severity) {
        return severity == ConflictSeverity.HIGH
                || severity == ConflictSeverity.CRITICAL
                || severity == ConflictSeverity.EMERGENCY;
    }

    public boolean isCriticalOrEmergency(ConflictSeverity severity) {
        return severity == ConflictSeverity.CRITICAL || severity == ConflictSeverity.EMERGENCY;
    }

    private ConflictSeverity determinePairSeverity(
            double distHoriz, double distVert, boolean isPredictedLoss, CpaResult cpa, SeparationThresholds t) {
        if (isImminentAcasRa(distHoriz, distVert, cpa, t)) {
            return ConflictSeverity.CRITICAL;
        }
        ConflictSeverity instant = determineSeverity(distHoriz, distVert, t);
        if (!isPredictedLoss || cpa == null) {
            return instant;
        }
        ConflictSeverity predicted = (cpa.dcpa() < (t.criticalHorizontalM() + 50.0)
                && cpa.projectedVertDist() < (t.criticalVerticalM() + 10.0)
                && cpa.tcpa() <= 45.0)
                        ? ConflictSeverity.HIGH
                        : ConflictSeverity.MEDIUM;
        return instant.ordinal() <= predicted.ordinal() ? instant : predicted;
    }

    private boolean isImmediateNmac(double distHoriz, double distVert, SeparationThresholds t) {
        return distHoriz < t.criticalHorizontalM() && distVert < t.criticalVerticalM();
    }

    private boolean isImminentAcasRa(double distHoriz, double distVert, CpaResult cpa, SeparationThresholds t) {
        return isImmediateNmac(distHoriz, distVert, t)
                || (cpa != null && cpa.acasRaBreachPredicted() && distHoriz < t.acasRaMaxDistanceM());
    }

    private double computeSumHorizontalPadding(TelemetrySample t1, TelemetrySample t2, double zScore) {
        double h1 = t1 != null && t1.horizontalAccuracyM() != null && t1.horizontalAccuracyM() > 0.0 ? t1.horizontalAccuracyM() : 0.0;
        double h2 = t2 != null && t2.horizontalAccuracyM() != null && t2.horizontalAccuracyM() > 0.0 ? t2.horizontalAccuracyM() : 0.0;
        return (h1 <= 0.0 && h2 <= 0.0) ? 0.0 : Math.round(Math.min(MAX_SUM_HORIZ_PADDING_M, zScore * Math.hypot(h1, h2)) * 100.0) / 100.0;
    }

    private double computeSumVerticalPadding(TelemetrySample t1, TelemetrySample t2, double zScore) {
        double v1 = t1 != null && t1.verticalAccuracyM() != null && t1.verticalAccuracyM() > 0.0 ? t1.verticalAccuracyM() : 0.0;
        double v2 = t2 != null && t2.verticalAccuracyM() != null && t2.verticalAccuracyM() > 0.0 ? t2.verticalAccuracyM() : 0.0;
        return (v1 <= 0.0 && v2 <= 0.0) ? 0.0 : Math.round(Math.min(MAX_SUM_VERT_PADDING_M, zScore * Math.hypot(v1, v2)) * 100.0) / 100.0;
    }

    private CpaResult calculateCpa(
            TelemetrySample t1, TelemetrySample t2, double effHorizM, double effVertM, SeparationThresholds t) {
        double lat1 = resolveDouble(t1.latitude(), 0.0);
        double lat2 = resolveDouble(t2.latitude(), 0.0);
        double lon1 = resolveDouble(t1.longitude(), 0.0);
        double lon2 = resolveDouble(t2.longitude(), 0.0);
        double midLatDeg = 0.5 * (lat1 + lat2);
        double dLonDeg = GeoMath.normalizeLongitudeDelta(lon2 - lon1);
        double dx = Math.toRadians(dLonDeg) * GeoMath.EARTH_RADIUS_M * Math.cos(Math.toRadians(midLatDeg));
        double dy = Math.toRadians(lat2 - lat1) * GeoMath.EARTH_RADIUS_M;
        double enuDist = Math.hypot(dx, dy);
        double currentDistance = (Math.abs(midLatDeg) < 85.0 && enuDist < SHORT_RANGE_ENU_MAX_M)
                ? enuDist : GeoMath.haversineMeters(lat1, lon1, lat2, lon2);

        double rz = resolveDouble(t2.effectiveAltitudeM(), 0.0) - resolveDouble(t1.effectiveAltitudeM(), 0.0);
        double speed1 = resolveDouble(t1.speedMps(), 0.0);
        double speed2 = resolveDouble(t2.speedMps(), 0.0);
        double heading1 = resolveDouble(t1.headingDeg(), 0.0);
        double heading2 = resolveDouble(t2.headingDeg(), 0.0);
        double dvx = speed2 * Math.sin(Math.toRadians(heading2)) - speed1 * Math.sin(Math.toRadians(heading1));
        double dvy = speed2 * Math.cos(Math.toRadians(heading2)) - speed1 * Math.cos(Math.toRadians(heading1));
        double dvz = resolveDouble(t2.verticalSpeedMps(), 0.0) - resolveDouble(t1.verticalSpeedMps(), 0.0);

        double vHorizSq = dvx * dvx + dvy * dvy;
        double horizTcpa = 0.0;
        double horizDcpa = currentDistance;
        if (vHorizSq >= 1e-6) {
            double rawTcpa = -(dx * dvx + dy * dvy) / vHorizSq;
            if (rawTcpa > 0.0) {
                horizTcpa = rawTcpa;
                horizDcpa = Math.hypot(dx + dvx * horizTcpa, dy + dvy * horizTcpa);
            }
        }
        double horizProjVert = Math.abs(rz + dvz * horizTcpa);
        CpaCylinderSolver.CylinderOverlap wellClear = CpaCylinderSolver.solveCylinderOverlap(
                dx, dy, rz, dvx, dvy, dvz, effHorizM, effVertM, t.predictedTcpaMaxSec());
        CpaCylinderSolver.CylinderOverlap acasRa = CpaCylinderSolver.solveCylinderOverlap(
                dx, dy, rz, dvx, dvy, dvz, t.criticalHorizontalM(), t.criticalVerticalM(), t.acasRaTcpaSec());

        double reportedTcpa = horizTcpa;
        double reportedDcpa = horizDcpa;
        double reportedVert = horizProjVert;
        if (wellClear.overlaps()) {
            double wH = 1.0 / Math.max(1.0, effHorizM * effHorizM);
            double wV = 1.0 / Math.max(1.0, effVertM * effVertM);
            double denom = wH * vHorizSq + wV * dvz * dvz;
            double tMin = denom > 1e-12
                    ? Math.max(wellClear.tIn(), Math.min(wellClear.tOut(), -(wH * (dx * dvx + dy * dvy) + wV * rz * dvz) / denom))
                    : wellClear.tIn();
            double dH = Math.hypot(dx + dvx * tMin, dy + dvy * tMin);
            double dV = Math.abs(rz + dvz * tMin);
            if (tMin > 0.0 && (dH >= effHorizM || dV >= effVertM)) {
                tMin = 0.5 * (wellClear.tIn() + wellClear.tOut());
                dH = Math.hypot(dx + dvx * tMin, dy + dvy * tMin);
                dV = Math.abs(rz + dvz * tMin);
            }
            reportedTcpa = tMin;
            reportedDcpa = dH;
            reportedVert = dV;
        }
        return new CpaResult(currentDistance, reportedTcpa, reportedDcpa, reportedVert, horizTcpa, horizDcpa,
                wellClear.overlaps(), wellClear.tIn(), wellClear.tOut(), acasRa.overlaps(), acasRa.tIn(), acasRa.tOut());
    }

    private static boolean hasTimeOverlap(Instant aStart, Instant aEnd, Instant bStart, Instant bEnd) {
        Instant ovStart = aStart.isAfter(bStart) ? aStart : bStart;
        Instant ovEnd = aEnd.isBefore(bEnd) ? aEnd : bEnd;
        return ovEnd.isAfter(ovStart);
    }

    private static double polylineDistanceMeters(List<Trajectory4DEngine.Waypoint3D> waypoints) {
        List<GeoMath.GeoPoint> pts = new ArrayList<>(waypoints.size());
        for (Trajectory4DEngine.Waypoint3D wp : waypoints) {
            pts.add(new GeoMath.GeoPoint(wp.lat(), wp.lon()));
        }
        return GeoMath.polylineDistanceMeters(pts);
    }

    private static double resolveDouble(Double value, double defaultValue) {
        return value != null ? value : defaultValue;
    }
}
