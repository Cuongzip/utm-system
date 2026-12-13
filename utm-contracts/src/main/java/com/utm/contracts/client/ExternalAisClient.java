package com.utm.contracts.client;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@HttpExchange(accept = "application/json", contentType = "application/json")
public interface ExternalAisClient {

    @GetExchange("/api/v1/weather/hub/{hubId}")
    WeatherSnapshot getHubWeather(@PathVariable("hubId") String hubId);

    @GetExchange("/api/v1/ais/adsb")
    List<AdsbAircraftSummary> getAdsbTraffic(
            @RequestParam("lat") double latitude,
            @RequestParam("lon") double longitude,
            @RequestParam(value = "radiusNm", required = false) Double radiusNm);

    @GetExchange("/api/v1/ais/notams")
    List<NotamSummary> getNotams(
            @RequestParam("lat") double latitude,
            @RequestParam("lon") double longitude);

    @GetExchange("/api/v1/briefings/flights/{flightId}")
    Map<String, Object> getFlightBriefing(@PathVariable("flightId") String flightId);

    record WeatherSnapshot(
            String hubId,
            Double windSpeedMs,
            Double windDirectionDeg,
            Double windGustMs,
            Double visibilityM,
            Double temperatureC,
            String goNoGoVerdict,
            Instant observedAt) {
    }

    record AdsbAircraftSummary(
            String icao24,
            String callsign,
            double latitude,
            double longitude,
            Double altitudeM,
            Double velocityMs,
            Double headingDeg) {
    }

    record NotamSummary(String id, String location, String text, Instant validFrom, Instant validTo) {
    }
}
