package com.utm.flight.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record WeatherGoNoGoClientVm(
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
        Boolean windVariable
) {
    public WeatherGoNoGoClientVm(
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
                flightCategory, nearestStation, windSource, reasons, null, null, null, null, null);
    }
}
