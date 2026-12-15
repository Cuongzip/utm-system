package com.utm.flightops.flight.infrastructure.client;

import com.utm.flightops.flight.infrastructure.config.FlightServiceUrlConfig;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service("flightAirspaceClientService")
@RequiredArgsConstructor
@Slf4j
public class AirspaceClientServiceImpl implements AirspaceClientService {

    private final RestClient restClient;
    private final FlightServiceUrlConfig serviceUrlConfig;

    @Override
    public AirspacePathCheckResultVm checkPath(List<List<Double>> routeCoordinates, Double defaultAltitude) {
        return checkPath(routeCoordinates, defaultAltitude, null, null);
    }

    @Override
    public AirspacePathCheckResultVm checkPath(
            List<List<Double>> routeCoordinates,
            Double defaultAltitude,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd
    ) {
        if (routeCoordinates == null || routeCoordinates.size() < 2) {
            return new AirspacePathCheckResultVm(true, List.of());
        }

        double fallbackAlt = defaultAltitude != null ? defaultAltitude : 50.0;
        List<Map<String, Object>> points = new ArrayList<>();
        for (List<Double> coord : routeCoordinates) {
            if (coord != null && coord.size() >= 2 && coord.get(0) != null && coord.get(1) != null) {
                double lon = coord.get(0);
                double lat = coord.get(1);
                double alt = coord.size() >= 3 && coord.get(2) != null ? coord.get(2) : fallbackAlt;
                points.add(Map.of("lat", lat, "lon", lon, "alt", alt));
            }
        }
        if (points.size() < 2) {
            return new AirspacePathCheckResultVm(true, List.of());
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("points", points);
        body.put("spacingM", 50.0);
        if (windowStart != null) {
            body.put("windowStart", windowStart);
        }
        if (windowEnd != null) {
            body.put("windowEnd", windowEnd);
        }

        String endpoint = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check-path";
        try {
            AirspacePathCheckResultVm result = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(AirspacePathCheckResultVm.class);
            return result != null ? result : new AirspacePathCheckResultVm(true, List.of());
        } catch (Exception ex) {
            log.warn("Airspace path check unavailable at {}: {}", endpoint, ex.getMessage());
            return null;
        }
    }
}
