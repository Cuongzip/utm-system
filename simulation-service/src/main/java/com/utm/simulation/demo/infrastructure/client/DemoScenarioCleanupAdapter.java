package com.utm.simulation.demo.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.simulation.demo.api.viewmodel.client.DroneClientVm;
import com.utm.simulation.demo.api.viewmodel.client.DroneListClientVm;
import com.utm.simulation.demo.api.viewmodel.client.FlightClientVm;
import com.utm.simulation.demo.api.viewmodel.client.FlightListClientVm;
import com.utm.simulation.demo.infrastructure.config.DemoServiceUrlConfig;
import com.utm.simulation.simulation.api.SimulationSessionPort;
import com.utm.simulation.simulation.api.SimulationSessionPort.SimulationSessionSummary;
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
public class DemoScenarioCleanupAdapter {

    private final RestClient restClient;
    private final DemoServiceUrlConfig serviceUrlConfig;
    private final DemoSystemAuthHeaderSupport authHeaderSupport;
    private final DemoDegradationTracker degradationTracker;
    private final DemoRegistryFlightHttpClient registryFlightClient;
    private final DemoSafetyCleanupHttpClient safetyCleanupClient;
    private final SimulationSessionPort simulationSessionPort;

    public DemoScenarioCleanupAdapter(
            RestClient restClient,
            DemoServiceUrlConfig serviceUrlConfig,
            DemoSystemAuthHeaderSupport authHeaderSupport,
            DemoDegradationTracker degradationTracker,
            DemoRegistryFlightHttpClient registryFlightClient,
            DemoSafetyCleanupHttpClient safetyCleanupClient,
            SimulationSessionPort simulationSessionPort) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.authHeaderSupport = authHeaderSupport;
        this.degradationTracker = degradationTracker;
        this.registryFlightClient = registryFlightClient;
        this.safetyCleanupClient = safetyCleanupClient;
        this.simulationSessionPort = simulationSessionPort;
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

        DegradedData<List<FlightClientVm>> candidateFlights = registryFlightClient.fetchAllFlights();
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

        safetyCleanupClient.resolveConflictsForDemoFlights(targetFlightIds);
        safetyCleanupClient.resolveAlertsForDemoTargets(targetFlightIds, targetDrones.keySet());
        safetyCleanupClient.resolveEmergenciesForDemoTargets(targetFlightIds, targetDrones.keySet());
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
            for (SimulationSessionSummary s : simulationSessionPort.getActiveSessions()) {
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
            DegradedData<Optional<FlightClientVm>> result = registryFlightClient.fetchFlightById(flightId);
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
            for (SimulationSessionSummary s : simulationSessionPort.findSessionsByFlightId(flightId, 10)) {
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
            simulationSessionPort.stopSession(sessionId);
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
}
