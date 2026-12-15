package com.utm.externalais.weather.api;

import java.util.List;
import java.util.Optional;

public interface WeatherAisFeedPort {

    Optional<WeatherGoNoGoSummary> getWeatherGoNoGo(String hubId);

    List<AdsbAircraftSummary> getAdsbAircraft();

    List<NotamNoticeSummary> getNotams();

    List<MetarStationSummary> getMetarReports();

    record WeatherGoNoGoSummary(
            String hubId,
            String hubName,
            String verdict,
            Double windSpeedMs,
            Double windGustMs,
            Integer windDirectionDeg,
            Double visibilityM,
            String flightCategory,
            String nearestStation,
            List<String> reasons) {
    }

    record AdsbAircraftSummary(
            String hex,
            String callsign,
            Double lat,
            Double lon,
            Double altitudeFt,
            Double groundSpeedKt,
            Double trackDeg,
            Double verticalRateFpm,
            Boolean onGround) {
    }

    record NotamNoticeSummary(
            String id,
            String icaoLocation,
            String subject,
            String significance,
            String scope,
            String text,
            Double latitude,
            Double longitude,
            Double radiusNm,
            Integer lowerFt,
            Integer upperFt,
            Double lowerLimitM,
            Double upperLimitM,
            String effectiveStart,
            String effectiveEnd,
            Boolean permanent) {
    }

    record MetarStationSummary(
            String icaoId,
            Double latitude,
            Double longitude,
            Double windSpeedMs,
            Double windGustMs) {
    }
}
