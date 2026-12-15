package com.utm.externalais.weather.domain.model;

import java.util.List;
import java.util.Map;

public final class WeatherAssessmentModels {

    private WeatherAssessmentModels() {
    }

    public record CloudLayer(String cover, Integer baseFt) {
    }

    public record MetarInput(
            String icaoId,
            Double windSpeedMs,
            Double windGustMs,
            Integer windDirectionDeg,
            Double visibilityM,
            String flightCategory,
            Double qnhHpa,
            Integer lowestCloudCeilingFtAgl,
            Boolean convectiveActivity,
            String precipitationType,
            Boolean windVariable) {
    }

    public record CurrentConditionsInput(
            Double windSpeedMs,
            Double windGustMs,
            Integer windDirectionDeg,
            Double visibilityM,
            Double precipitationMm,
            Integer weatherCode,
            String flightCategory,
            Double qnhHpa,
            Integer lowestCloudCeilingFtAgl,
            Boolean convectiveActivity,
            String precipitationType,
            Boolean windVariable) {
    }

    public record SigmetInput(String firId, String hazard) {
    }

    public record ReasonEntry(String code, Map<String, Object> params, String defaultMessage) {
        public ReasonEntry(String code, String defaultMessage) {
            this(code, Map.of(), defaultMessage);
        }
    }

    public record GoNoGoAssessment(
            String verdict,
            double windSpeedMs,
            Double windGustMs,
            Integer windDirectionDeg,
            Double visibilityM,
            String flightCategory,
            String windSource,
            List<String> reasons,
            List<ReasonEntry> reasonEntries,
            Double qnhHpa,
            Integer lowestCloudCeilingFtAgl,
            boolean convectiveActivity,
            String precipitationType,
            boolean windVariable) {
    }

    public record WeatherAlertEntry(
            String type,
            String severity,
            String title,
            String message,
            Double value,
            Double threshold,
            String unit,
            ReasonEntry titleReason,
            ReasonEntry messageReason) {
    }
}
