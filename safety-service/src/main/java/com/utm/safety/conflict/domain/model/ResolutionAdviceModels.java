package com.utm.safety.conflict.domain.model;

import java.util.Map;

public final class ResolutionAdviceModels {

    private ResolutionAdviceModels() {
    }

    public record LocalizedDescriptor(String code, Map<String, Object> params, String defaultMessage) {
        public LocalizedDescriptor(String code, String defaultMessage) {
            this(code, Map.of(), defaultMessage);
        }
    }

    public record GeoPoint(double lat, double lon) {
    }

    public record LateralBypassCandidates(
            GeoPoint rightPoint,
            GeoPoint leftPoint,
            double forwardM,
            double offsetM,
            double interceptTimeSec
    ) {
    }

    public record LateralBypassPlan(
            double lat,
            double lon,
            double offsetMeters,
            double expectedGainM,
            int delaySeconds,
            boolean rightTurn,
            boolean airspaceSafe
    ) {
    }

    public record AdviceOptionPlan(
            String strategy,
            int rank,
            String commandType,
            Map<String, Object> recommendedActions,
            double expectedSeparationGainM,
            int estimatedDelaySeconds,
            String rationale,
            LocalizedDescriptor rationaleDescriptor
    ) {
    }

    public record EffectiveAirspaceBreach(
            String zoneId,
            String zoneUuidOrNull,
            ConflictSeverity severity,
            String description,
            String alertMessage,
            Double thresholdAltitude,
            String messageKey,
            Map<String, Object> messageParams,
            String alertMessageKey,
            Map<String, Object> alertMessageParams
    ) {
    }
}
