package com.utm.intelligence.infrastructure.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.common.DegradedData;
import com.utm.intelligence.infrastructure.config.ServiceUrlConfig;
import com.utm.intelligence.shared.model.ConflictClientVm;
import com.utm.intelligence.shared.model.EmergencyIncidentClientVm;
import com.utm.intelligence.shared.model.EmergencyPageClientVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
@Slf4j
public class SafetyCoordinationHttpClient {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final SystemAuthHeaderSupport authHeaderSupport;
    private final UpstreamDegradationTracker degradationTracker;
    private final ObjectMapper objectMapper;

    public SafetyCoordinationHttpClient(
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            SystemAuthHeaderSupport authHeaderSupport,
            UpstreamDegradationTracker degradationTracker,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.authHeaderSupport = authHeaderSupport;
        this.degradationTracker = degradationTracker;
        this.objectMapper = objectMapperProvider != null
                ? objectMapperProvider.getIfAvailable(() -> CommonJacksonConfig.SHARED_MAPPER)
                : CommonJacksonConfig.SHARED_MAPPER;
    }

    public DegradedData<List<ConflictClientVm>> fetchActiveConflicts() {
        try {
            List<ConflictClientVm> res = restClient.get()
                    .uri(serviceUrlConfig.getConflictUrl() + "/api/v1/conflicts/active")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            return DegradedData.live(res != null ? res : Collections.emptyList());
        } catch (Exception ex) {
            degradationTracker.recordFailure("conflict", "getActiveConflicts", ex);
            return DegradedData.unavailable("conflict");
        }
    }

    public DegradedData<List<EmergencyIncidentClientVm>> fetchEmergencyIncidents(boolean activeOnly) {
        try {
            if (activeOnly) {
                List<EmergencyIncidentClientVm> list = restClient.get()
                        .uri(serviceUrlConfig.getEmergencyUrl() + "/api/v1/emergency/incidents/active")
                        .retrieve()
                        .body(new ParameterizedTypeReference<>() {
                        });
                return DegradedData.live(list != null ? list : Collections.emptyList());
            }
            EmergencyPageClientVm page = restClient.get()
                    .uri(serviceUrlConfig.getEmergencyUrl() + "/api/v1/emergency/incidents?limit=25")
                    .retrieve()
                    .body(EmergencyPageClientVm.class);
            List<EmergencyIncidentClientVm> items = page != null && page.items() != null
                    ? page.items()
                    : new ArrayList<>();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("emergency", "getEmergencyIncidents", ex);
            return DegradedData.unavailable("emergency");
        }
    }

    public DegradedData<Boolean> sendDroneCommand(
            String droneId,
            String flightId,
            String commandType,
            int priority,
            Map<String, Object> parameters) {
        if (droneId == null || droneId.isBlank() || commandType == null || commandType.isBlank()) {
            return DegradedData.live(false);
        }
        try {
            String paramsJson = parameters != null && !parameters.isEmpty()
                    ? objectMapper.writeValueAsString(parameters)
                    : "{}";
            Map<String, Object> cmdBody = new LinkedHashMap<>();
            cmdBody.put("commandType", commandType.trim().toUpperCase(Locale.ROOT));
            if (flightId != null && !flightId.isBlank()) {
                cmdBody.put("flightId", flightId.trim());
            }
            cmdBody.put("priority", priority);
            cmdBody.put("parameters", paramsJson);

            restClient.post()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones/{droneId}/commands", droneId.trim())
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cmdBody)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Dispatched Foresight resolution C2 command {} to drone {} (flight={})",
                    commandType, droneId, flightId);
            return DegradedData.live(true);
        } catch (Exception ex) {
            degradationTracker.recordFailure("drone", "sendDroneCommand", ex);
            return DegradedData.unavailable("drone");
        }
    }

    public void resolveConflictsForFlight(
            String flightId,
            String partnerFlightId,
            String strategy,
            Map<String, Object> actions) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        DegradedData<List<ConflictClientVm>> active = fetchActiveConflicts();
        if (!active.isAvailable()) {
            return;
        }
        resolveConflictsForFlightFromList(
                flightId, partnerFlightId, strategy, actions, active.data(), true, true);
    }

    public void resolveConflictsForFlightFromList(
            String flightId,
            String partnerFlightId,
            String strategy,
            Map<String, Object> actions,
            List<ConflictClientVm> activeConflicts,
            boolean pairwiseOnly,
            boolean markForesightApplied) {
        if (flightId == null || flightId.isBlank() || activeConflicts == null || activeConflicts.isEmpty()) {
            return;
        }
        String cleanFlightId = flightId.trim();
        String cleanPartnerId = (partnerFlightId != null && !partnerFlightId.isBlank()) ? partnerFlightId.trim() : null;
        String resolvedStrategy = (strategy != null && !strategy.isBlank()) ? strategy.trim() : "auto_cleared";
        for (ConflictClientVm c : activeConflicts) {
            if (c == null || c.id() == null) {
                continue;
            }
            if (pairwiseOnly && (c.secondaryFlightId() == null || c.secondaryFlightId().isBlank())) {
                continue;
            }
            boolean matchesPrimary = cleanFlightId.equals(c.primaryFlightId())
                    || cleanFlightId.equals(c.secondaryFlightId());
            if (!matchesPrimary) {
                continue;
            }
            if (cleanPartnerId != null
                    && !cleanPartnerId.equals(c.primaryFlightId())
                    && !cleanPartnerId.equals(c.secondaryFlightId())) {
                continue;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("strategy", resolvedStrategy);
            Map<String, Object> actionMeta = new LinkedHashMap<>();
            actionMeta.put("appliedForesightStrategy", resolvedStrategy);
            if (markForesightApplied) {
                actionMeta.put("appliedBy", "foresight_4d");
                actionMeta.put("actingFlightId", cleanFlightId);
            }
            if (actions != null) {
                actionMeta.putAll(actions);
            }
            body.put("actions", actionMeta);
            try {
                restClient.post()
                        .uri(serviceUrlConfig.getConflictUrl() + "/api/v1/conflicts/{id}/resolve", c.id())
                        .headers(authHeaderSupport.systemAuthHeaders())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception ex) {
                degradationTracker.recordFailure("conflict", "resolveConflict", ex);
            }
        }
    }

    public void resetForesightTacticalState() {
        try {
            restClient.post()
                    .uri(serviceUrlConfig.getSafetyUrl() + "/api/v1/foresight/reset-state")
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            degradationTracker.recordFailure("safety-service", "resetForesightTacticalState", ex);
        }
    }
}
