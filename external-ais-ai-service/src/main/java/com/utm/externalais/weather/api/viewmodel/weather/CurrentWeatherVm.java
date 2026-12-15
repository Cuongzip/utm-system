package com.utm.externalais.weather.api.viewmodel.weather;

import java.time.ZonedDateTime;

public record CurrentWeatherVm(
        String hubId,
        String hubName,
        Double latitude,
        Double longitude,
        Double temperatureC,
        Double apparentTemperatureC,
        Integer humidityPct,
        Double windSpeedMs,
        Double windGustMs,
        Integer windDirectionDeg,
        Double visibilityM,
        Integer cloudCoverPct,
        Double pressureHpa,
        Double precipitationMm,
        Integer weatherCode,
        String conditionSummary,
        String flightCategory,
        String flightConditions,
        ZonedDateTime observedAt,
        Double qnhHpa,
        String qnhArea,
        Integer lowestCloudCeilingFtAgl,
        Boolean convectiveActivity,
        String precipitationType,
        Boolean windVariable
) {
    public CurrentWeatherVm(
            String hubId,
            String hubName,
            Double latitude,
            Double longitude,
            Double temperatureC,
            Double apparentTemperatureC,
            Integer humidityPct,
            Double windSpeedMs,
            Double windGustMs,
            Integer windDirectionDeg,
            Double visibilityM,
            Integer cloudCoverPct,
            Double pressureHpa,
            Double precipitationMm,
            Integer weatherCode,
            String conditionSummary,
            String flightCategory,
            String flightConditions,
            ZonedDateTime observedAt
    ) {
        this(hubId, hubName, latitude, longitude, temperatureC, apparentTemperatureC, humidityPct,
                windSpeedMs, windGustMs, windDirectionDeg, visibilityM, cloudCoverPct, pressureHpa,
                precipitationMm, weatherCode, conditionSummary, flightCategory, flightConditions,
                observedAt, pressureHpa, hubName, null, null, null, null);
    }
}
