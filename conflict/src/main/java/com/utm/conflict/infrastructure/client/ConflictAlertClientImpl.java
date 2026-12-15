package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.AlertTriggerPostVm;
import com.utm.conflict.infrastructure.config.ServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
@Slf4j
public class ConflictAlertClientImpl implements ConflictAlertClient {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final ConflictUpstreamDegradationTracker degradationTracker;

    public ConflictAlertClientImpl(
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            ConflictUpstreamDegradationTracker degradationTracker) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker != null ? degradationTracker : ConflictUpstreamDegradationTracker.noop();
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
            degradationTracker.recordFailure("alert", "triggerAlert", ex);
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
        } catch (HttpClientErrorException.NotFound ignored) {
            // No linked alert exists for this conflict.
        } catch (Exception ex) {
            if (!ConflictUpstreamDegradationTracker.isNotFound(ex)) {
                degradationTracker.recordFailure("alert", "autoResolveByConflict", ex);
            }
        }
    }
}
