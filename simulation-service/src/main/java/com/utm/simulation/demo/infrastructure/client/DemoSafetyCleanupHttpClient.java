package com.utm.simulation.demo.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.simulation.demo.api.viewmodel.client.AlertClientVm;
import com.utm.simulation.demo.api.viewmodel.client.ConflictClientVm;
import com.utm.simulation.demo.api.viewmodel.client.EmergencyIncidentClientVm;
import com.utm.simulation.demo.infrastructure.config.DemoServiceUrlConfig;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class DemoSafetyCleanupHttpClient {

    private final RestClient restClient;
    private final DemoServiceUrlConfig serviceUrlConfig;
    private final DemoSystemAuthHeaderSupport authHeaderSupport;
    private final DemoDegradationTracker degradationTracker;

    public DemoSafetyCleanupHttpClient(
            RestClient restClient,
            DemoServiceUrlConfig serviceUrlConfig,
            DemoSystemAuthHeaderSupport authHeaderSupport,
            DemoDegradationTracker degradationTracker) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.authHeaderSupport = authHeaderSupport;
        this.degradationTracker = degradationTracker;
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

    public void resolveConflictsForDemoFlights(Set<String> targetFlightIds) {
        if (targetFlightIds == null || targetFlightIds.isEmpty()) {
            return;
        }
        DegradedData<List<ConflictClientVm>> active = fetchActiveConflicts();
        if (!active.isAvailable()) {
            return;
        }
        Map<String, Object> resetActions = Map.of("reason", "4D Foresight demo reset");
        for (String flightId : targetFlightIds) {
            resolveConflictsForFlightFromList(flightId, "auto_cleared", resetActions, active.data());
        }
    }

    public void resolveAlertsForDemoTargets(Set<String> flightIds, Set<String> droneIds) {
        if ((flightIds == null || flightIds.isEmpty()) && (droneIds == null || droneIds.isEmpty())) {
            return;
        }
        try {
            List<AlertClientVm> activeAlerts = restClient.get()
                    .uri(serviceUrlConfig.getAlertUrl() + "/api/v1/alerts/active")
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (activeAlerts == null) {
                return;
            }
            for (AlertClientVm alert : activeAlerts) {
                if (alert == null || alert.id() == null) {
                    continue;
                }
                boolean matches = (flightIds != null && alert.flightId() != null && flightIds.contains(alert.flightId()))
                        || (droneIds != null && alert.droneId() != null && droneIds.contains(alert.droneId()));
                if (matches) {
                    try {
                        restClient.post()
                                .uri(serviceUrlConfig.getAlertUrl() + "/api/v1/alerts/{id}/resolve", alert.id())
                                .headers(authHeaderSupport.systemAuthHeaders())
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(Map.of("resolutionNotes", "4D Foresight demo scenario reset"))
                                .retrieve()
                                .toBodilessEntity();
                    } catch (Exception ex) {
                        degradationTracker.recordFailure("alert", "resolveDemoAlert", ex);
                    }
                }
            }
        } catch (Exception ex) {
            degradationTracker.recordFailure("alert", "listActiveAlertsForDemoCleanup", ex);
        }
    }

    public void resolveEmergenciesForDemoTargets(Set<String> flightIds, Set<String> droneIds) {
        try {
            List<EmergencyIncidentClientVm> activeIncidents = restClient.get()
                    .uri(serviceUrlConfig.getEmergencyUrl() + "/api/v1/emergency/incidents/active")
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (activeIncidents == null) {
                return;
            }
            for (EmergencyIncidentClientVm incident : activeIncidents) {
                if (incident == null || incident.id() == null) {
                    continue;
                }
                boolean matchesDrone = droneIds != null && incident.droneId() != null
                        && droneIds.contains(incident.droneId());
                boolean matchesFlight = flightIds != null && incident.flightId() != null
                        && flightIds.contains(incident.flightId());
                boolean matchesDemoMessage = incident.message() != null
                        && (incident.message().toUpperCase(Locale.ROOT).contains("FL-DEMO-")
                                || incident.message().toUpperCase(Locale.ROOT).contains("VN-DEMO-FS"));
                if (matchesDrone || matchesFlight || matchesDemoMessage) {
                    try {
                        restClient.post()
                                .uri(serviceUrlConfig.getEmergencyUrl()
                                        + "/api/v1/emergency/incidents/{id}/resolve", incident.id())
                                .headers(authHeaderSupport.systemAuthHeaders())
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(Map.of("resolutionNotes", "4D Foresight demo scenario reset"))
                                .retrieve()
                                .toBodilessEntity();
                    } catch (Exception ex) {
                        degradationTracker.recordFailure("emergency", "resolveDemoEmergency", ex);
                    }
                }
            }
        } catch (Exception ex) {
            degradationTracker.recordFailure("emergency", "listActiveEmergenciesForDemoCleanup", ex);
        }
    }

    private DegradedData<List<ConflictClientVm>> fetchActiveConflicts() {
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

    private void resolveConflictsForFlightFromList(
            String flightId,
            String strategy,
            Map<String, Object> actions,
            List<ConflictClientVm> activeConflicts) {
        if (flightId == null || flightId.isBlank() || activeConflicts == null || activeConflicts.isEmpty()) {
            return;
        }
        String cleanFlightId = flightId.trim();
        for (ConflictClientVm c : activeConflicts) {
            if (c == null || c.id() == null) {
                continue;
            }
            boolean matchesPrimary = cleanFlightId.equals(c.primaryFlightId())
                    || cleanFlightId.equals(c.secondaryFlightId());
            if (!matchesPrimary) {
                continue;
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("strategy", strategy);
            Map<String, Object> actionMeta = new LinkedHashMap<>();
            actionMeta.put("appliedForesightStrategy", strategy);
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
}
