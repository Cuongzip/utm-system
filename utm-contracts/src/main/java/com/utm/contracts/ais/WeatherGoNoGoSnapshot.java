package com.utm.contracts.ais;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record WeatherGoNoGoSnapshot(
        String hubId,
        String hubName,
        String verdict,
        Double windSpeedMs,
        Double windGustMs,
        Integer windDirectionDeg,
        Double visibilityM,
        String flightCategory,
        String nearestStation,
        String windSource,
        List<String> reasons,
        Double qnhHpa,
        Integer lowestCloudCeilingFtAgl,
        Boolean convectiveActivity,
        String precipitationType,
        Boolean windVariable,
        Instant evaluatedAt
) {
    public WeatherGoNoGoSnapshot {
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
    }

    public WeatherGoNoGoSnapshot(
            String hubId,
            String hubName,
            String verdict,
            Double windSpeedMs,
            Double windGustMs,
            Integer windDirectionDeg,
            Double visibilityM,
            String flightCategory,
            String nearestStation,
            String windSource,
            List<String> reasons
    ) {
        this(hubId, hubName, verdict, windSpeedMs, windGustMs, windDirectionDeg, visibilityM,
                flightCategory, nearestStation, windSource, reasons,
                null, null, null, null, null, Instant.now());
    }
}
