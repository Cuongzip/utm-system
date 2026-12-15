package com.utm.intelligence.demo.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.intelligence.infrastructure.client.FlightOperationsHttpClient;
import com.utm.intelligence.infrastructure.client.SafetyCoordinationHttpClient;
import com.utm.intelligence.infrastructure.client.SystemAuthHeaderSupport;
import com.utm.intelligence.infrastructure.client.UpstreamDegradationTracker;
import com.utm.intelligence.infrastructure.config.ServiceUrlConfig;
import com.utm.intelligence.shared.model.AlertClientVm;
import com.utm.intelligence.shared.model.ConflictClientVm;
import com.utm.intelligence.shared.model.DroneClientVm;
import com.utm.intelligence.shared.model.DroneListClientVm;
import com.utm.intelligence.shared.model.EmergencyIncidentClientVm;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.FlightListClientVm;
import com.utm.intelligence.shared.model.SimulationSessionClientVm;
import com.utm.intelligence.shared.model.SimulationSessionListClientVm;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
public class DemoScenarioCleanupHttpClient {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final SystemAuthHeaderSupport authHeaderSupport;
    private final UpstreamDegradationTracker degradationTracker;
    private final FlightOperationsHttpClient flightOpsClient;
    private final SafetyCoordinationHttpClient safetyClient;

    public DemoScenarioCleanupHttpClient(
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            SystemAuthHeaderSupport authHeaderSupport,
            UpstreamDegradationTracker degradationTracker,
            FlightOperationsHttpClient flightOpsClient,
            SafetyCoordinationHttpClient safetyClient) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.authHeaderSupport = authHeaderSupport;
        this.degradationTracker = degradationTracker;
        this.flightOpsClient = flightOpsClient;
        this.safetyClient = safetyClient;
    }

    public void cleanupDemoScenario(
            Collection<String> trackedFlightIds,
            Map<String, String> trackedDroneHubs) {
        Set<String> targetFlightIds = new LinkedHashSet<>();
        if (trackedFlightIds != null) {
            for (String fid : trackedFlightIds) {
                if (fid != null && !fid.isBlank()) {
                    targetFlightIds.add(fid.trim());
                }
            }
        }
        Map<String, String> targetDrones = new LinkedHashMap<>();
        if (trackedDroneHubs != null) {
            targetDrones.putAll(trackedDroneHubs);
        }

        DegradedData<List<FlightClientVm>> candidateFlights = flightOpsClient.fetchFlights(null, null);
        if (candidateFlights.isAvailable()) {
            for (FlightClientVm f : candidateFlights.data()) {
                if (f != null && f.id() != null && f.flightNumber() != null
                        && f.flightNumber().toUpperCase(Locale.ROOT).startsWith("FL-DEMO-")) {
                    targetFlightIds.add(f.id());
                    if (f.droneId() != null && f.departureHubId() != null) {
                        targetDrones.putIfAbsent(f.droneId(), f.departureHubId());
                    }
                }
            }
        }

        for (DroneClientVm d : searchDrones("VN-DEMO-FS")) {
            if (d != null && d.id() != null && d.registrationNumber() != null
                    && d.registrationNumber().toUpperCase(Locale.ROOT).startsWith("VN-DEMO-FS")) {
                String hubId = d.homeHubId() != null ? d.homeHubId() : d.currentHubId();
                if (hubId != null && !hubId.isBlank()) {
                    targetDrones.putIfAbsent(d.id(), hubId);
                }
                targetFlightIds.addAll(findFlightIdsByDrone(d.id()));
            }
        }

        for (String flightId : targetFlightIds) {
            stopSimulationSessionsByFlight(flightId);
            abortFlightIfNonTerminal(flightId);
        }
        stopSimulationSessionsByDrones(targetDrones.keySet());
        for (Map.Entry<String, String> entry : targetDrones.entrySet()) {
            resetDemoDroneToHub(entry.getKey(), entry.getValue());
        }

        if (!targetFlightIds.isEmpty()) {
            DegradedData<List<ConflictClientVm>> activeConflicts = safetyClient.fetchActiveConflicts();
            if (activeConflicts.isAvailable()) {
                Map<String, Object> resetActions = Map.of("reason", "4D Foresight demo reset");
                for (String flightId : targetFlightIds) {
                    safetyClient.resolveConflictsForFlightFromList(
                            flightId, null, "auto_cleared", resetActions, activeConflicts.data(), false, false);
                }
            }
        }

        resolveAlertsForDemoTargets(targetFlightIds, targetDrones.keySet());
        resolveEmergenciesForDemoTargets(targetFlightIds, targetDrones.keySet());
    }

    public List<DroneClientVm> searchDrones(String search) {
        try {
            DroneListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones?limit=20&search={search}", search)
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .retrieve()
                    .body(DroneListClientVm.class);
            return res != null && res.items() != null ? res.items() : Collections.emptyList();
        } catch (Exception ex) {
            degradationTracker.recordFailure("drone", "searchDrones", ex);
            return Collections.emptyList();
        }
    }

    public void cancelNonTerminalFlightsByDrone(String droneId) {
        for (String flightId : findFlightIdsByDrone(droneId)) {
            stopSimulationSessionsByFlight(flightId);
            abortFlightIfNonTerminal(flightId);
        }
    }

    public void stopSimulationSessionsByDrones(Set<String> droneIds) {
        if (droneIds == null || droneIds.isEmpty()) {
            return;
        }
        try {
            List<SimulationSessionClientVm> active = restClient.get()
                    .uri(serviceUrlConfig.getSimulationUrl() + "/api/v1/simulation/sessions/active")
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (active == null) {
                return;
            }
            for (SimulationSessionClientVm s : active) {
                if (s != null && s.id() != null && s.droneId() != null && droneIds.contains(s.droneId())) {
                    stopSimulationSession(s.id());
                }
            }
        } catch (Exception ex) {
            degradationTracker.recordFailure("simulation", "stopSimulationSessionsByDrones", ex);
        }
    }

    public void abortFlightIfNonTerminal(String flightId) {
        try {
            DegradedData<Optional<FlightClientVm>> result = flightOpsClient.fetchFlightById(flightId);
            FlightClientVm flight = result.isAvailable() ? result.data().orElse(null) : null;
            if (flight == null) {
                return;
            }
            String st = flight.status();
            if (st != null) {
                String lower = st.trim().toLowerCase(Locale.ROOT);
                if ("completed".equals(lower) || "cancelled".equals(lower) || "emergency_landing".equals(lower)) {
                    return;
                }
            }
            restClient.post()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights/{id}/abort", flightId)
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("reason", "4D Foresight demo scenario reset"))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            degradationTracker.recordFailure("flight", "abortDemoFlight", ex);
        }
    }

    public void resetDemoDroneToHub(String droneId, String hubId) {
        if (droneId == null || droneId.isBlank()) {
            return;
        }
        try {
            Map<String, Object> resetPayload = new LinkedHashMap<>();
            resetPayload.put("status", "available");
            resetPayload.put("currentBatteryPct", 100.0);
            if (hubId != null && !hubId.isBlank()) {
                resetPayload.put("homeHubId", hubId);
                resetPayload.put("currentHubId", hubId);
            }
            restClient.put()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones/{id}", droneId)
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(resetPayload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            degradationTracker.recordFailure("drone", "resetDemoDroneToHub", ex);
        }
    }

    private void stopSimulationSessionsByFlight(String flightId) {
        try {
            SimulationSessionListClientVm list = restClient.get()
                    .uri(serviceUrlConfig.getSimulationUrl()
                            + "/api/v1/simulation/sessions?limit=10&flightId={flightId}", flightId)
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .retrieve()
                    .body(SimulationSessionListClientVm.class);
            if (list == null || list.items() == null) {
                return;
            }
            for (SimulationSessionClientVm s : list.items()) {
                if (s != null && s.id() != null
                        && ("running".equalsIgnoreCase(s.status()) || "paused".equalsIgnoreCase(s.status()))) {
                    stopSimulationSession(s.id());
                }
            }
        } catch (Exception ex) {
            degradationTracker.recordFailure("simulation", "stopSimulationSessionsByFlight", ex);
        }
    }

    private void stopSimulationSession(String sessionId) {
        try {
            restClient.post()
                    .uri(serviceUrlConfig.getSimulationUrl() + "/api/v1/simulation/sessions/{id}/stop", sessionId)
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            degradationTracker.recordFailure("simulation", "stopSimulationSession", ex);
        }
    }

    private Set<String> findFlightIdsByDrone(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Collections.emptySet();
        }
        try {
            FlightListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights?limit=30&droneId={droneId}", droneId)
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .retrieve()
                    .body(FlightListClientVm.class);
            if (res == null || res.items() == null) {
                return Collections.emptySet();
            }
            Set<String> ids = new LinkedHashSet<>();
            for (FlightClientVm f : res.items()) {
                if (f != null && f.id() != null && !f.id().isBlank()) {
                    ids.add(f.id().trim());
                }
            }
            return ids;
        } catch (Exception ex) {
            degradationTracker.recordFailure("flight", "findFlightIdsByDrone", ex);
            return Collections.emptySet();
        }
    }

    private void resolveAlertsForDemoTargets(Set<String> flightIds, Set<String> droneIds) {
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

    private void resolveEmergenciesForDemoTargets(Set<String> flightIds, Set<String> droneIds) {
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
}
