package com.utm.externalais.weather.api.viewmodel.weather;

import com.utm.contracts.viewmodel.common.LocalizedMessageVm;

import java.time.ZonedDateTime;
import java.util.List;

public record WeatherGoNoGoVm(
        String hubId,
        String hubName,
        String verdict,
        Double windSpeedMs,
        Double windGustMs,
        Integer windDirectionDeg,
        Double visibilityM,
        String flightCategory,
        String nearestStation,
        Double stationDistanceKm,
        String windSource,
        int activeSigmetsCount,
        List<String> reasons,
        MetarReportVm metar,
        CurrentWeatherVm currentWeather,
        ZonedDateTime evaluatedAt,
        List<LocalizedMessageVm> reasonMessages,
        Double qnhHpa,
        Integer lowestCloudCeilingFtAgl,
        Boolean convectiveActivity,
        String precipitationType,
        Boolean windVariable
) {
    public WeatherGoNoGoVm {
        reasonMessages = reasonMessages != null ? List.copyOf(reasonMessages) : List.of();
    }

    public WeatherGoNoGoVm(
            String hubId,
            String hubName,
            String verdict,
            Double windSpeedMs,
            Double windGustMs,
            Integer windDirectionDeg,
            Double visibilityM,
            String flightCategory,
            String nearestStation,
            Double stationDistanceKm,
            String windSource,
            int activeSigmetsCount,
            List<String> reasons,
            MetarReportVm metar,
            CurrentWeatherVm currentWeather,
            ZonedDateTime evaluatedAt,
            List<LocalizedMessageVm> reasonMessages
    ) {
        this(hubId, hubName, verdict, windSpeedMs, windGustMs, windDirectionDeg, visibilityM,
                flightCategory, nearestStation, stationDistanceKm, windSource, activeSigmetsCount,
                reasons, metar, currentWeather, evaluatedAt, reasonMessages,
                null, null, null, null, null);
    }

    public WeatherGoNoGoVm(
            String hubId,
            String hubName,
            String verdict,
            Double windSpeedMs,
            Double windGustMs,
            Integer windDirectionDeg,
            Double visibilityM,
            String flightCategory,
            String nearestStation,
            Double stationDistanceKm,
            String windSource,
            int activeSigmetsCount,
            List<String> reasons,
            MetarReportVm metar,
            CurrentWeatherVm currentWeather,
            ZonedDateTime evaluatedAt
    ) {
        this(hubId, hubName, verdict, windSpeedMs, windGustMs, windDirectionDeg, visibilityM,
                flightCategory, nearestStation, stationDistanceKm, windSource, activeSigmetsCount,
                reasons, metar, currentWeather, evaluatedAt, List.of(), null, null, null, null, null);
    }
}
