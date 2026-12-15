package com.utm.safety.conflict.domain.policy;

import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.model.EncounterGeometry;
import com.utm.safety.conflict.domain.model.FlightCandidate;
import com.utm.safety.conflict.domain.model.TargetClass;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.starter.math.GeoMath;

import java.time.Instant;

public class SeraPriorityPolicy {

    private static final double SHORT_RANGE_BEARING_MAX_SQ_M = 50_000.0 * 50_000.0;

    public record Participant(
            String id,
            TargetClass targetClass,
            boolean manned,
            boolean specialOperation,
            int priority,
            Double lat,
            Double lon,
            Double headingDeg,
            Double speedMps
    ) {
    }

    public record Decision(
            EncounterGeometry encounterGeometry,
            String giveWayFlightId,
            String rightOfWayFlightId,
            String rightOfWayRule,
            boolean bothMustAlterRight
    ) {
    }

    public record StrategicArbitration(
            boolean blocking,
            String arbitration,
            int candidatePriority,
            int existingPriority
    ) {
    }

    public Participant participant(FlightCandidate flight, TelemetrySample tel, boolean manned) {
        String id = flight != null && flight.id() != null ? flight.id() : (tel != null ? tel.flightId() : null);
        String flightType = flight != null && flight.flightType() != null ? flight.flightType().trim() : "";
        boolean inEmergency = (flight != null && flight.status() != null
                && ("diverted".equalsIgnoreCase(flight.status().trim())
                        || "emergency_landing".equalsIgnoreCase(flight.status().trim())))
                || (tel != null && tel.emergencyManeuverOrStatus());
        boolean special = (flight != null && Boolean.TRUE.equals(flight.specialOperation()))
                || "emergency".equalsIgnoreCase(flightType)
                || "medical".equalsIgnoreCase(flightType)
                || (!manned && inEmergency);
        int priority = flight != null && flight.priority() != null
                ? flight.priority()
                : (special ? 100 : 0);
        if (special) {
            priority = Math.max(priority, 100);
        }
        TargetClass targetClass = manned
                ? TargetClass.MANNED_AIRCRAFT
                : (special ? TargetClass.SPECIAL_OPERATION_UAS : TargetClass.STANDARD_UAS);
        return new Participant(
                id,
                targetClass,
                manned,
                special,
                priority,
                tel != null ? tel.latitude() : null,
                tel != null ? tel.longitude() : null,
                tel != null ? tel.headingDeg() : null,
                tel != null ? tel.speedMps() : null);
    }

    public Decision evaluate(Participant a, Participant b) {
        if (a == null || b == null || a.id() == null || b.id() == null) {
            return new Decision(EncounterGeometry.UNKNOWN, a != null ? a.id() : null, b != null ? b.id() : null,
                    "SERA_3210_UNCLASSIFIED", false);
        }

        GeometryClassification geom = classifyGeometry(a, b);
        if (a.manned() != b.manned()) {
            Participant yielder = a.manned() ? b : a;
            Participant keeper = a.manned() ? a : b;
            return new Decision(geom.geometry(), yielder.id(), keeper.id(), "SERA_3210_MANNED_PRIORITY", false);
        }
        if (a.specialOperation() != b.specialOperation()) {
            Participant yielder = a.specialOperation() ? b : a;
            Participant keeper = a.specialOperation() ? a : b;
            return new Decision(geom.geometry(), yielder.id(), keeper.id(), "SERA_3210_SPECIAL_OPS", false);
        }
        if (a.priority() != b.priority()) {
            Participant yielder = a.priority() < b.priority() ? a : b;
            Participant keeper = yielder == a ? b : a;
            return new Decision(geom.geometry(), yielder.id(), keeper.id(), "SERA_3210_PRIORITY", false);
        }

        if (geom.geometry() == EncounterGeometry.OVERTAKING && geom.overtakingId() != null) {
            String yielderId = geom.overtakingId();
            String keeperId = yielderId.equals(a.id()) ? b.id() : a.id();
            return new Decision(EncounterGeometry.OVERTAKING, yielderId, keeperId, "SERA_3210_OVERTAKING_YIELDS", false);
        }

        if (geom.geometry() == EncounterGeometry.HEAD_ON) {
            Participant tieBreakYielder = a.id().compareTo(b.id()) >= 0 ? a : b;
            Participant keeper = tieBreakYielder == a ? b : a;
            return new Decision(EncounterGeometry.HEAD_ON, tieBreakYielder.id(), keeper.id(),
                    "SERA_3210_HEAD_ON_BOTH_RIGHT", true);
        }

        if (geom.relAB() != null && geom.relBA() != null) {
            boolean bOnRightOfA = geom.relAB() > 5.0 && geom.relAB() <= 110.0;
            boolean aOnRightOfB = geom.relBA() > 5.0 && geom.relBA() <= 110.0;
            if (bOnRightOfA && !aOnRightOfB) {
                return new Decision(geom.geometry(), a.id(), b.id(), "SERA_3210_CROSSING_RIGHT_YIELDS", false);
            }
            if (aOnRightOfB && !bOnRightOfA) {
                return new Decision(geom.geometry(), b.id(), a.id(), "SERA_3210_CROSSING_RIGHT_YIELDS", false);
            }
            double rightWeightA = Math.cos(Math.toRadians(geom.relAB() - 55.0));
            double rightWeightB = Math.cos(Math.toRadians(geom.relBA() - 55.0));
            if (Math.abs(rightWeightA - rightWeightB) > 1e-4) {
                Participant yielder = rightWeightA > rightWeightB ? a : b;
                Participant keeper = yielder == a ? b : a;
                return new Decision(geom.geometry(), yielder.id(), keeper.id(), "SERA_3210_CROSSING_RIGHT_YIELDS", false);
            }
        }

        Participant fallbackYielder = a.id().compareTo(b.id()) >= 0 ? a : b;
        Participant keeper = fallbackYielder == a ? b : a;
        return new Decision(geom.geometry(), fallbackYielder.id(), keeper.id(),
                "SERA_3210_CROSSING_RIGHT_YIELDS", false);
    }

    public ConflictType toConflictType(EncounterGeometry geometry) {
        if (geometry == null) {
            return ConflictType.SEPARATION_MINIMUM;
        }
        return switch (geometry) {
            case HEAD_ON -> ConflictType.HEAD_ON;
            case CONVERGING -> ConflictType.CONVERGENCE;
            case OVERTAKING, AIRSPACE_OR_SINGLE, UNKNOWN -> ConflictType.SEPARATION_MINIMUM;
        };
    }

    public int resolveEffectivePriority(Integer priority, Boolean specialOperation) {
        int base = priority != null ? Math.max(0, Math.min(100, priority)) : 0;
        return Boolean.TRUE.equals(specialOperation) ? Math.max(100, base) : base;
    }

    public StrategicArbitration arbitrateStrategicPriority(
            Integer candidatePriorityRaw,
            Boolean candidateSpecialOp,
            Instant candidateSubmittedAt,
            FlightCandidate existing) {
        int candidatePriority = resolveEffectivePriority(candidatePriorityRaw, candidateSpecialOp);
        int otherPriority = resolveEffectivePriority(
                existing != null ? existing.priority() : null,
                existing != null ? existing.specialOperation() : null);

        boolean earlierSubmissionPreemption = candidatePriority == otherPriority
                && existing != null
                && existing.status() != null
                && ("planned".equalsIgnoreCase(existing.status().trim())
                        || "scheduled".equalsIgnoreCase(existing.status().trim()))
                && candidateSubmittedAt != null
                && existing.createdOn() != null
                && candidateSubmittedAt.isBefore(existing.createdOn());
        boolean blocking = candidatePriority <= otherPriority && !earlierSubmissionPreemption;
        String arbitration;
        if (candidatePriority > otherPriority) {
            arbitration = "PREEMPTS_LOWER_PRIORITY";
        } else if (earlierSubmissionPreemption) {
            arbitration = "PREEMPTS_FCFS_EARLIER_SUBMISSION";
        } else if (candidatePriority < otherPriority) {
            arbitration = "BLOCKED_BY_HIGHER_PRIORITY";
        } else {
            arbitration = "BLOCKED_FCFS";
        }
        return new StrategicArbitration(blocking, arbitration, candidatePriority, otherPriority);
    }

    private record GeometryClassification(
            EncounterGeometry geometry,
            String overtakingId,
            Double relAB,
            Double relBA
    ) {
    }

    private GeometryClassification classifyGeometry(Participant a, Participant b) {
        if (a.headingDeg() == null || b.headingDeg() == null) {
            return new GeometryClassification(EncounterGeometry.UNKNOWN, null, null, null);
        }
        double hdgDiff = angularDiffDeg(a.headingDeg(), b.headingDeg());
        if (a.lat() == null || a.lon() == null || b.lat() == null || b.lon() == null) {
            if (hdgDiff >= 140.0) {
                return new GeometryClassification(EncounterGeometry.HEAD_ON, null, null, null);
            }
            if (hdgDiff >= 45.0) {
                return new GeometryClassification(EncounterGeometry.CONVERGING, null, null, null);
            }
            return new GeometryClassification(EncounterGeometry.OVERTAKING, null, null, null);
        }

        double thetaAB = bearingDeg(a.lat(), a.lon(), b.lat(), b.lon());
        double thetaBA = (thetaAB + 180.0) % 360.0;
        double relAB = signedAngleDiffDeg(thetaAB, a.headingDeg());
        double relBA = signedAngleDiffDeg(thetaBA, b.headingDeg());

        if (hdgDiff >= 140.0 && (Math.abs(relAB) <= 95.0 || Math.abs(relBA) <= 95.0)) {
            return new GeometryClassification(EncounterGeometry.HEAD_ON, null, relAB, relBA);
        }

        double speedA = a.speedMps() != null ? a.speedMps() : 15.0;
        double speedB = b.speedMps() != null ? b.speedMps() : 15.0;
        boolean bBehindA = Math.abs(relAB) > 110.0 && Math.abs(relBA) <= 75.0 && hdgDiff <= 70.0
                && speedB >= speedA - 1.0;
        boolean aBehindB = Math.abs(relBA) > 110.0 && Math.abs(relAB) <= 75.0 && hdgDiff <= 70.0
                && speedA >= speedB - 1.0;

        if (bBehindA && !aBehindB) {
            return new GeometryClassification(EncounterGeometry.OVERTAKING, b.id(), relAB, relBA);
        }
        if (aBehindB && !bBehindA) {
            return new GeometryClassification(EncounterGeometry.OVERTAKING, a.id(), relAB, relBA);
        }
        return new GeometryClassification(EncounterGeometry.CONVERGING, null, relAB, relBA);
    }

    private static double angularDiffDeg(double a, double b) {
        double d = Math.abs(a - b) % 360.0;
        return d > 180.0 ? 360.0 - d : d;
    }

    private static double signedAngleDiffDeg(double targetDeg, double refDeg) {
        double d = ((targetDeg - refDeg) % 360.0 + 540.0) % 360.0 - 180.0;
        return d <= -180.0 ? 180.0 : d;
    }

    private static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double midLatDeg = 0.5 * (lat1 + lat2);
        double dLonDeg = lon2 - lon1;
        if (Math.abs(dLonDeg) <= 180.0 && Math.abs(midLatDeg) < 85.0) {
            double dx = Math.toRadians(dLonDeg) * GeoMath.EARTH_RADIUS_M * Math.cos(Math.toRadians(midLatDeg));
            double dy = Math.toRadians(lat2 - lat1) * GeoMath.EARTH_RADIUS_M;
            if ((dx * dx + dy * dy) < SHORT_RANGE_BEARING_MAX_SQ_M) {
                return (Math.toDegrees(Math.atan2(dx, dy)) + 360.0) % 360.0;
            }
        }
        return GeoMath.initialBearingDegrees(lat1, lon1, lat2, lon2);
    }
}
