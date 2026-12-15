package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import com.utm.flightops.flight.domain.model.ConformanceStatus;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;

public class ConformanceHysteresisPolicy {

    public static final double HYSTERESIS_CLEAR_RATIO = 0.85;
    public static final double OI_MIN_CONFORMANCE_PERCENT = 95.0;
    public static final long OI_MAX_DURATION_PER_EXCURSION_SEC = 10L;
    public static final int OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR = 18;
    public static final long EXCURSION_WINDOW_SECONDS = 3600L;
    public static final long MAX_RECOVERABLE_NON_CONFORMING_SEC = 60L;
    public static final long MIN_EVALUATED_SECONDS_FOR_RATE_BREACH = 20L;
    public static final long MAX_EVAL_DELTA_SEC = 300L;
    public static final double CONTINGENCY_TRANSITION_ARC_BUFFER_M = 60.0;
    public static final double VERTICAL_CONTINGENT_THRESHOLD_M = 35.0;
    public static final double VERTICAL_EMERGENCY_THRESHOLD_M = 50.0;

    public record EnvelopeThresholds(
            double lateralLimitM,
            double verticalLimitM,
            double lateralContingentThresholdM,
            double lateralEmergencyThresholdM,
            double verticalContingentThresholdM,
            double verticalEmergencyThresholdM) {
    }

    public record RollingExcursionRate(double ratePerHour, ExcursionWindowState prunedWindow) {
    }

    public EnvelopeThresholds computeThresholds(
            double corridorRadiusM,
            double altitudeBufferM,
            BreachHysteresisState prevBreach,
            boolean inContingencyTransition) {
        boolean prevLateralBreached = prevBreach != null && prevBreach.lateralBreached();
        boolean prevVerticalBreached = prevBreach != null && prevBreach.verticalBreached();

        double lateralLimitM = prevLateralBreached ? (corridorRadiusM * HYSTERESIS_CLEAR_RATIO) : corridorRadiusM;
        double verticalLimitM = prevVerticalBreached ? (altitudeBufferM * HYSTERESIS_CLEAR_RATIO) : altitudeBufferM;

        double lateralContingentM = Math.max(2.0 * corridorRadiusM, corridorRadiusM + 15.0);
        double lateralEmergencyM = Math.max(3.0 * corridorRadiusM, corridorRadiusM + 35.0);
        if (inContingencyTransition) {
            lateralLimitM = Math.max(lateralLimitM, CONTINGENCY_TRANSITION_ARC_BUFFER_M);
            lateralContingentM = Math.max(lateralContingentM, CONTINGENCY_TRANSITION_ARC_BUFFER_M * 1.5);
            lateralEmergencyM = Math.max(lateralEmergencyM, CONTINGENCY_TRANSITION_ARC_BUFFER_M * 2.0);
        }
        double verticalContingentM = Math.max(VERTICAL_CONTINGENT_THRESHOLD_M, 2.0 * altitudeBufferM);
        double verticalEmergencyM = Math.max(VERTICAL_EMERGENCY_THRESHOLD_M, 3.0 * altitudeBufferM);

        return new EnvelopeThresholds(
                lateralLimitM,
                verticalLimitM,
                lateralContingentM,
                lateralEmergencyM,
                verticalContingentM,
                verticalEmergencyM);
    }

    public long computeEvalDeltaSeconds(ZonedDateTime previousEvaluatedAt, ZonedDateTime now) {
        if (previousEvaluatedAt == null || now == null) {
            return 0L;
        }
        long diff = Duration.between(previousEvaluatedAt, now).getSeconds();
        return Math.max(0L, Math.min(diff, MAX_EVAL_DELTA_SEC));
    }

    public double computeConformanceRatePct(long totalEval, long totalNonConf, Double previousRate) {
        if (totalEval <= 0L) {
            return previousRate != null ? previousRate : 100.0;
        }
        long compliantSec = Math.max(0L, totalEval - totalNonConf);
        return Math.round(((double) compliantSec / (double) totalEval) * 1000.0) / 10.0;
    }

    public RollingExcursionRate computeRollingExcursionsPerHour(
            ExcursionWindowState window,
            Instant now,
            int persistedExcursionCount,
            long totalEvalSec) {
        if (window == null) {
            double rate = persistedExcursionCount / Math.max(1.0, totalEvalSec / 3600.0);
            return new RollingExcursionRate(rate, null);
        }
        Instant cutoff = now.minusSeconds(EXCURSION_WINDOW_SECONDS);
        ExcursionWindowState pruned = window.pruneBefore(cutoff);
        int untracked = Math.max(0, persistedExcursionCount - pruned.trackedCount());
        if (untracked == 0) {
            return new RollingExcursionRate(pruned.recentTimestamps().size(), pruned);
        }
        double flightHours = Math.max(1.0, totalEvalSec / 3600.0);
        double rate = pruned.recentTimestamps().size() + (untracked / flightHours);
        return new RollingExcursionRate(rate, pruned);
    }

    public boolean isExcursionRateExceeded(double excursionsPerHour) {
        return excursionsPerHour > OI_MAX_EXCURSIONS_PER_FLIGHT_HOUR;
    }

    public boolean isRateBelowMinimum(long totalEvalSec, double conformanceRatePct) {
        return totalEvalSec >= MIN_EVALUATED_SECONDS_FOR_RATE_BREACH
                && conformanceRatePct < OI_MIN_CONFORMANCE_PERCENT;
    }

    public long computeExcursionDurationSeconds(ZonedDateTime excursionStartedAt, ZonedDateTime now) {
        if (excursionStartedAt == null || now == null) {
            return 0L;
        }
        return Math.max(0L, Duration.between(excursionStartedAt, now).getSeconds());
    }

    public boolean isRecoverableTimeoutExceeded(
            ConformanceStatus resolved,
            boolean activelyNonNominal,
            boolean excursionRateExceeded,
            ZonedDateTime nonConformingSince,
            ZonedDateTime now) {
        boolean enforceRecoverableTimeout = activelyNonNominal || excursionRateExceeded;
        if (resolved != ConformanceStatus.NON_CONFORMING || !enforceRecoverableTimeout || nonConformingSince == null) {
            return false;
        }
        long unrecoveredSec = Math.max(0L, Duration.between(nonConformingSince, now).getSeconds());
        return unrecoveredSec > MAX_RECOVERABLE_NON_CONFORMING_SEC;
    }

    public boolean shouldResetRecoverableTimers(
            ConformanceStatus resolved,
            boolean activelyNonNominal,
            boolean excursionRateExceeded) {
        return resolved == ConformanceStatus.CONFORMANT || !(activelyNonNominal || excursionRateExceeded);
    }
}
