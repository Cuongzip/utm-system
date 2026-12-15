package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.AlertTriggerPostVm;
import com.utm.conflict.infrastructure.config.ServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
@Slf4j
public class ConflictAlertClientImpl implements ConflictAlertClient {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    public ConflictAlertClientImpl(RestClient restClient, ServiceUrlConfig serviceUrlConfig) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
    }

    @Override
    public void triggerAlert(AlertTriggerPostVm payload) {
        if (payload == null) {
            return;
        }
        try {
            String url = serviceUrlConfig.getAlertUrl() + "/api/v1/alerts";
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Triggered operational alert [{}] for flight '{}' in alert service",
                    payload.alertType(), payload.flightId());
        } catch (Exception ex) {
            log.warn("Failed to trigger operational alert in alert service for flight '{}': {}",
                    payload.flightId(), ex.getMessage());
        }
    }

    @Override
    public void autoResolveByConflict(String conflictId, String resolutionNotes) {
        if (conflictId == null || conflictId.isBlank()) {
            return;
        }
        try {
            String url = serviceUrlConfig.getAlertUrl() + "/api/v1/alerts/resolve-by-conflict/" + conflictId;
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("resolutionNotes", resolutionNotes))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.debug("Could not auto-resolve alerts for conflict '{}': {}", conflictId, ex.getMessage());
        }
    }
}
