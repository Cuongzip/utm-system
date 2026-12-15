package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.conflict.infrastructure.config.ServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@Slf4j
public class ConflictTelemetryClientImpl implements ConflictTelemetryClient {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    public ConflictTelemetryClientImpl(RestClient restClient, ServiceUrlConfig serviceUrlConfig) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
    }

    @Override
    public Map<String, TelemetryBriefVm> getActiveTelemetryByFlight() {
        try {
            String url = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/active";
            List<TelemetryBriefVm> activeList = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (activeList == null || activeList.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<String, TelemetryBriefVm> byFlight = new LinkedHashMap<>();
            for (TelemetryBriefVm t : activeList) {
                if (t != null && t.flightId() != null && !t.flightId().isBlank()) {
                    byFlight.putIfAbsent(t.flightId().trim(), t);
                }
            }
            return byFlight;
        } catch (Exception ex) {
            log.debug("Could not batch-fetch active telemetry: {}", ex.getMessage());
            return Collections.emptyMap();
        }
    }

    @Override
    public TelemetryBriefVm getLatestTelemetry(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return null;
        }
        try {
            String url = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/" + flightId + "/latest";
            return restClient.get().uri(url).retrieve().body(TelemetryBriefVm.class);
        } catch (Exception ex) {
            log.debug("No latest telemetry record for flight {}: {}", flightId, ex.getMessage());
            return null;
        }
    }
}
