package com.utm.simulation.simulation.infrastructure.client;

import com.utm.contracts.utils.ClientUrlUtils;
import com.utm.simulation.simulation.api.viewmodel.client.TelemetryLatestVm;
import com.utm.simulation.simulation.api.viewmodel.client.TelemetryPushVm;
import com.utm.simulation.simulation.infrastructure.config.ServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;

@Service
@Slf4j
public class TelemetryClientServiceImpl implements TelemetryClientService {

    private static final ParameterizedTypeReference<List<TelemetryLatestVm>> TELEMETRY_LIST_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    public TelemetryClientServiceImpl(RestClient restClient, ServiceUrlConfig serviceUrlConfig) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
    }

    @Override
    public void pushTelemetry(TelemetryPushVm telemetry) {
        pushTelemetry(telemetry, null);
    }

    @Override
    public void pushTelemetry(TelemetryPushVm telemetry, String bearerToken) {
        if (telemetry == null) {
            return;
        }
        String endpoint = buildBaseUrl() + "/api/v1/telemetry";
        try {
            var request = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(telemetry);
            if (bearerToken != null && !bearerToken.isBlank()) {
                request.header("Authorization", "Bearer " + bearerToken.replace("Bearer ", "").trim());
            }
            request.retrieve().toBodilessEntity();
            log.trace("Pushed simulation telemetry tick for drone '{}'", telemetry.droneId());
        } catch (Exception ex) {
            log.warn("Failed to push telemetry tick for drone '{}': {}", telemetry.droneId(), ex.getMessage());
        }
    }

    @Override
    public void pushTelemetryBatch(List<TelemetryPushVm> batch, String bearerToken) {
        if (batch == null || batch.isEmpty()) {
            return;
        }
        if (batch.size() == 1) {
            pushTelemetry(batch.getFirst(), bearerToken);
            return;
        }
        String endpoint = buildBaseUrl() + "/api/v1/telemetry/batch";
        try {
            var request = restClient.post()
                    .uri(endpoint)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(batch);
            if (bearerToken != null && !bearerToken.isBlank()) {
                request.header("Authorization", "Bearer " + bearerToken.replace("Bearer ", "").trim());
            }
            request.retrieve().toBodilessEntity();
            log.trace("Pushed simulation telemetry batch of {} ticks", batch.size());
        } catch (Exception ex) {
            log.warn("Failed to push telemetry batch ({} ticks): {}", batch.size(), ex.getMessage());
        }
    }

    @Override
    public Optional<TelemetryLatestVm> getLatestFlightTelemetry(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }
        String endpoint = buildBaseUrl() + "/api/v1/telemetry/flight/" + flightId.trim() + "/latest";
        try {
            TelemetryLatestVm latest = restClient.get()
                    .uri(endpoint)
                    .retrieve()
                    .body(TelemetryLatestVm.class);
            return Optional.ofNullable(latest);
        } catch (Exception ex) {
            log.debug("No existing telemetry found for flight '{}': {}", flightId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<TelemetryLatestVm> getLatestDroneTelemetry(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        String endpoint = buildBaseUrl() + "/api/v1/telemetry/drone/" + droneId.trim() + "/latest";
        try {
            TelemetryLatestVm latest = restClient.get()
                    .uri(endpoint)
                    .retrieve()
                    .body(TelemetryLatestVm.class);
            return Optional.ofNullable(latest);
        } catch (Exception ex) {
            log.debug("No existing telemetry found for drone '{}': {}", droneId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public boolean supportsBulkActiveTelemetry() {
        return true;
    }

    @Override
    public Optional<List<TelemetryLatestVm>> getActiveTelemetry() {
        String endpoint = buildBaseUrl() + "/api/v1/telemetry/active";
        try {
            List<TelemetryLatestVm> active = restClient.get()
                    .uri(endpoint)
                    .retrieve()
                    .body(TELEMETRY_LIST_TYPE);
            return Optional.of(active != null ? active : List.of());
        } catch (Exception ex) {
            log.debug("Failed to fetch active telemetry snapshot: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private String buildBaseUrl() {
        String configured = serviceUrlConfig.telemetry() != null ? serviceUrlConfig.telemetry().url() : null;
        return ClientUrlUtils.normalizeBaseUrl(configured, "http://telemetry-gateway-service:8089", "");
    }
}
