package com.utm.externalais.weather.api.viewmodel.weather;

import java.time.ZonedDateTime;
import java.util.List;

public record MetarReportVm(
        String icaoId,
        String stationName,
        Double latitude,
        Double longitude,
        String rawOb,
        String flightCategory,
        Double temperatureC,
        Double dewpointC,
        Integer windDirectionDeg,
        Double windSpeedKt,
        Double windSpeedMs,
        Double windGustKt,
        Double windGustMs,
        Double visibilityM,
        Double altimeterHpa,
        List<String> clouds,
        ZonedDateTime observationTime,
        Double qnhHpa,
        String qnhArea,
        Integer lowestCloudCeilingFtAgl,
        Boolean convectiveActivity,
        String precipitationType,
        Boolean windVariable
) {
    public MetarReportVm(
            String icaoId,
            String stationName,
            Double latitude,
            Double longitude,
            String rawOb,
            String flightCategory,
            Double temperatureC,
            Double dewpointC,
            Integer windDirectionDeg,
            Double windSpeedKt,
            Double windSpeedMs,
            Double windGustKt,
            Double windGustMs,
            Double visibilityM,
            Double altimeterHpa,
            List<String> clouds,
            ZonedDateTime observationTime
    ) {
        this(icaoId, stationName, latitude, longitude, rawOb, flightCategory, temperatureC, dewpointC,
                windDirectionDeg, windSpeedKt, windSpeedMs, windGustKt, windGustMs, visibilityM,
                altimeterHpa, clouds, observationTime,
                altimeterHpa, icaoId != null ? icaoId + " TMA" : null, null, null, null, null);
    }
}
