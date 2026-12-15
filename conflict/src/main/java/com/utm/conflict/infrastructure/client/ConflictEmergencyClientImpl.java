package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.EmergencyReportPostVm;
import com.utm.conflict.infrastructure.config.ServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
@Slf4j
public class ConflictEmergencyClientImpl implements ConflictEmergencyClient {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    public ConflictEmergencyClientImpl(RestClient restClient, ServiceUrlConfig serviceUrlConfig) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
    }

    @Override
    public void reportCollisionIncident(EmergencyReportPostVm payload, String conflictId, String executedAction) {
        String emergencyUrl = serviceUrlConfig.getEmergencyUrl();
        if (payload == null || emergencyUrl == null || emergencyUrl.isBlank()
                || payload.droneId() == null || payload.droneId().isBlank()) {
            return;
        }
        try {
            String url = emergencyUrl + "/api/v1/emergency/incidents";
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            log.warn("Recorded NMAC blackbox incident for conflict '{}' (flight '{}', drone '{}', action={})",
                    conflictId, payload.flightId(), payload.droneId(), executedAction);
        } catch (Exception ex) {
            log.warn("Failed to escalate collision emergency for flight '{}': {}", payload.flightId(), ex.getMessage());
        }
    }

    @Override
    public void autoResolveByConflict(String conflictId, String resolutionNotes) {
        if (conflictId == null || conflictId.isBlank()) {
            return;
        }
        String emergencyUrl = serviceUrlConfig.getEmergencyUrl();
        if (emergencyUrl == null || emergencyUrl.isBlank()) {
            return;
        }
        try {
            String url = emergencyUrl + "/api/v1/emergency/incidents/resolve-by-conflict/" + conflictId.trim();
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("resolutionNotes", resolutionNotes))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.debug("Could not auto-resolve linked emergency incidents for conflict '{}': {}",
                    conflictId, ex.getMessage());
        }
    }
}
