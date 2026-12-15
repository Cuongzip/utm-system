package com.utm.safety.conflict.infrastructure.client;

import com.utm.safety.conflict.infrastructure.config.ConflictServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
@Slf4j
public class ConflictDroneCommandClientImpl implements ConflictDroneCommandClient {

    private final RestClient restClient;
    private final ConflictServiceUrlConfig serviceUrlConfig;
    private final ConflictUpstreamDegradationTracker degradationTracker;

    public ConflictDroneCommandClientImpl(
            RestClient restClient,
            ConflictServiceUrlConfig serviceUrlConfig,
            ConflictUpstreamDegradationTracker degradationTracker) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker != null ? degradationTracker : ConflictUpstreamDegradationTracker.noop();
    }

    @Override
    public boolean dispatchCommand(
            String droneId, String flightId, String commandType, int priority, String parametersJson) {
        if (droneId == null || droneId.isBlank() || flightId == null || flightId.isBlank() || commandType == null) {
            return false;
        }
        String droneUrl = serviceUrlConfig.getDroneUrl();
        if (droneUrl == null || droneUrl.isBlank()) {
            return false;
        }
        try {
            String url = droneUrl + "/api/v1/drones/" + droneId.trim() + "/commands";
            restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "commandType", commandType,
                            "flightId", flightId.trim(),
                            "priority", priority,
                            "parameters", parametersJson != null ? parametersJson : "{}"))
                    .retrieve()
                    .toBodilessEntity();
            log.info("Dispatched C2 command {} (priority={}) to drone {} for flight {}",
                    commandType, priority, droneId, flightId);
            return true;
        } catch (Exception ex) {
            degradationTracker.recordFailure("drone", "dispatchCommand", ex);
            return false;
        }
    }
}
