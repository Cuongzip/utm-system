package com.utm.safety.conflict.domain.model;

public record CpaResult(
        double currentDistance,
        double tcpa,
        double dcpa,
        double projectedVertDist,
        double horizTcpa,
        double horizDcpa,
        boolean wellClearBreachPredicted,
        double wellClearEntrySec,
        double wellClearExitSec,
        boolean acasRaBreachPredicted,
        double acasRaEntrySec,
        double acasRaExitSec
) {
}
