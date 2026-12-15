package com.utm.safety.conflict.domain.model;

public record PairSeparationAssessment(
        double distHorizM,
        double distVertM,
        double sumHorizPaddingM,
        double sumVertPaddingM,
        CpaResult cpa,
        boolean separationLoss,
        boolean predictedLoss,
        boolean immediateNmac,
        boolean imminentAcasRa,
        ConflictSeverity severity,
        double midLat,
        double midLon,
        double midAlt,
        int timeToConflictSec,
        boolean horizontallyClear,
        boolean verticallyClear
) {
    public boolean activeViolation() {
        return separationLoss || predictedLoss;
    }
}
