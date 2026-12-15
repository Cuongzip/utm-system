package com.utm.emergency.infrastructure.client;

import com.utm.emergency.infrastructure.config.ServiceUrlConfig;
import com.utm.emergency.api.viewmodel.client.AlertPostVm;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class AlertClientServiceImpl implements AlertClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final EmergencyUpstreamDegradationTracker degradationTracker;

    @Override
    public void publishAlert(AlertPostVm alertPostVm) {
        try {
            var url = serviceUrlConfig.getAlertUrl() + "/api/v1/alerts";
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(alertPostVm)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception e) {
            if (degradationTracker != null) {
                degradationTracker.recordFailure("alert", "publishAlert", e);
            }
        }
    }

    @Override
    public void resolveAlertsByIncident(String incidentId, String resolutionNotes) {
        if (incidentId == null || incidentId.isBlank()) {
            return;
        }
        try {
            var url = serviceUrlConfig.getAlertUrl() + "/api/v1/alerts/resolve-by-incident/" + incidentId.trim();
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("resolutionNotes",
                            resolutionNotes != null && !resolutionNotes.isBlank()
                                    ? resolutionNotes
                                    : "Linked emergency incident resolved"))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ignored) {
            // No linked alerts exist for this incident.
        } catch (Exception e) {
            if (!EmergencyUpstreamDegradationTracker.isNotFound(e) && degradationTracker != null) {
                degradationTracker.recordFailure("alert", "resolveAlertsByIncident", e);
            }
        }
    }
}
