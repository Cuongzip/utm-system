package com.utm.weatherais.viewmodel.weather;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;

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
        List<LocalizedMessageVm> reasonMessages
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
            ZonedDateTime evaluatedAt
    ) {
        this(hubId, hubName, verdict, windSpeedMs, windGustMs, windDirectionDeg, visibilityM,
                flightCategory, nearestStation, stationDistanceKm, windSource, activeSigmetsCount,
                reasons, metar, currentWeather, evaluatedAt, List.of());
    }
}
