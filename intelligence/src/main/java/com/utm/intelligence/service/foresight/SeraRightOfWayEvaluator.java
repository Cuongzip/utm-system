package com.utm.intelligence.service.foresight;

public final class SeraRightOfWayEvaluator {

    private SeraRightOfWayEvaluator() {
    }

    public enum EncounterGeometry {
        HEAD_ON,
        CONVERGING,
        OVERTAKING,
        UNKNOWN
    }

    public record Participant(
            String id,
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
            String giveWayObjectId,
            String rightOfWayObjectId,
            String rightOfWayRule,
            boolean bothMustAlterRight
    ) {
    }

    public static Decision evaluate(Participant a, Participant b) {
        if (a == null || b == null || a.id() == null || b.id() == null) {
            return new Decision(EncounterGeometry.UNKNOWN, a != null ? a.id() : null,
                    b != null ? b.id() : null, "SERA_3210_UNCLASSIFIED", false);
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
            double relAB = geom.relAB();
            double relBA = geom.relBA();
            // SERA.3210(c)(2)-(3): forward-right converging sector (5, 110] complements < 70 deg rear overtaking cone
            boolean bOnRightOfA = relAB > 5.0 && relAB <= 110.0;
            boolean aOnRightOfB = relBA > 5.0 && relBA <= 110.0;
            if (bOnRightOfA && !aOnRightOfB) {
                return new Decision(geom.geometry(), a.id(), b.id(), "SERA_3210_CROSSING_RIGHT_YIELDS", false);
            }
            if (aOnRightOfB && !bOnRightOfA) {
                return new Decision(geom.geometry(), b.id(), a.id(), "SERA_3210_CROSSING_RIGHT_YIELDS", false);
            }
            if (bOnRightOfA && aOnRightOfB) {
                double rightWeightA = Math.cos(Math.toRadians(relAB - 55.0));
                double rightWeightB = Math.cos(Math.toRadians(relBA - 55.0));
                if (Math.abs(rightWeightA - rightWeightB) > 1e-4) {
                    Participant yielder = rightWeightA > rightWeightB ? a : b;
                    Participant keeper = yielder == a ? b : a;
                    return new Decision(geom.geometry(), yielder.id(), keeper.id(), "SERA_3210_CROSSING_RIGHT_YIELDS", false);
                }
            }
        }

        Participant fallbackYielder = a.id().compareTo(b.id()) >= 0 ? a : b;
        Participant keeper = fallbackYielder == a ? b : a;
        return new Decision(geom.geometry(), fallbackYielder.id(), keeper.id(),
                "SERA_3210_CROSSING_RIGHT_YIELDS", false);
    }

    private record GeometryClassification(
            EncounterGeometry geometry,
            String overtakingId,
            Double relAB,
            Double relBA
    ) {
    }

    private static GeometryClassification classifyGeometry(Participant a, Participant b) {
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
        double dLat = lat2 - lat1;
        double dLon = lon2 - lon1;
        if (Math.abs(dLat) <= 2.0 && Math.abs(dLon) <= 2.0) {
            double avgLatRad = Math.toRadians((lat1 + lat2) * 0.5);
            double dx = dLon * Math.max(0.1, Math.cos(avgLatRad));
            if (Math.abs(dx) < 1e-12 && Math.abs(dLat) < 1e-12) {
                return 0.0;
            }
            return (Math.toDegrees(Math.atan2(dx, dLat)) + 360.0) % 360.0;
        }
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLonRad = Math.toRadians(dLon);
        double y = Math.sin(dLonRad) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLonRad);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }
}
