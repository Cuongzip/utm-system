package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.AirspaceCheckPostVm;
import com.utm.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.conflict.infrastructure.config.ServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@Component
@Slf4j
public class ConflictAirspaceClientImpl implements ConflictAirspaceClient {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    public ConflictAirspaceClientImpl(RestClient restClient, ServiceUrlConfig serviceUrlConfig) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
    }

    @Override
    public AirspaceCheckResponseVm checkPoint(double lat, double lon, Double alt) {
        try {
            String url = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check";
            return restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new AirspaceCheckPostVm(lat, lon, alt))
                    .retrieve()
                    .body(AirspaceCheckResponseVm.class);
        } catch (Exception ex) {
            log.debug("Airspace compliance check failed for [lat={}, lon={}, alt={}]: {}", lat, lon, alt, ex.getMessage());
            return null;
        }
    }

    @Override
    public Boolean checkPointSafe(double lat, double lon, double alt) {
        AirspaceCheckResponseVm res = checkPoint(lat, lon, alt);
        return res != null ? res.safe() : null;
    }

    @Override
    public Boolean checkPathOrPointSafe(double startLat, double startLon, double endLat, double endLon, double alt) {
        try {
            String pathUrl = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check-path";
            Map<String, Object> pathPayload = Map.of(
                    "points", List.of(
                            new AirspaceCheckPostVm(startLat, startLon, alt),
                            new AirspaceCheckPostVm(endLat, endLon, alt)),
                    "spacingM", 100.0);
            AirspaceCheckResponseVm pathRes = restClient.post()
                    .uri(pathUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(pathPayload)
                    .retrieve()
                    .body(AirspaceCheckResponseVm.class);
            if (pathRes != null) {
                return pathRes.safe();
            }
        } catch (Exception ex) {
            log.debug("Could not verify bypass path via check-path, falling back to endpoint check: {}", ex.getMessage());
        }
        return checkPointSafe(endLat, endLon, alt);
    }
}
