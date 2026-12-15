package com.utm.intelligence.demo.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.intelligence.infrastructure.client.FlightOperationsHttpClient;
import com.utm.intelligence.infrastructure.client.SystemAuthHeaderSupport;
import com.utm.intelligence.infrastructure.client.UpstreamDegradationTracker;
import com.utm.intelligence.infrastructure.config.ServiceUrlConfig;
import com.utm.intelligence.shared.model.DemoFlightLaunchSpec;
import com.utm.intelligence.shared.model.DroneClientVm;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.LaunchedDemoFlightVm;
import com.utm.intelligence.shared.model.RoutePointVm;
import com.utm.intelligence.shared.model.SimulationSessionClientVm;
import com.utm.intelligence.shared.model.SimulationSessionListClientVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Component
@Slf4j
public class DemoFlightLauncherHttpClient {

    private static final String DEFAULT_DEMO_OWNER_ID = "f110bb18-c585-459d-adc2-d3f023c93aa3";

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final SystemAuthHeaderSupport authHeaderSupport;
    private final UpstreamDegradationTracker degradationTracker;
    private final FlightOperationsHttpClient flightOpsClient;
    private final DemoScenarioCleanupHttpClient cleanupClient;

    public DemoFlightLauncherHttpClient(
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            SystemAuthHeaderSupport authHeaderSupport,
            UpstreamDegradationTracker degradationTracker,
            FlightOperationsHttpClient flightOpsClient,
            DemoScenarioCleanupHttpClient cleanupClient) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.authHeaderSupport = authHeaderSupport;
        this.degradationTracker = degradationTracker;
        this.flightOpsClient = flightOpsClient;
        this.cleanupClient = cleanupClient;
    }

    public DegradedData<Optional<LaunchedDemoFlightVm>> createAndLaunchDemoFlight(DemoFlightLaunchSpec spec) {
        if (spec == null || spec.departureHubId() == null || spec.arrivalHubId() == null
                || spec.waypoints() == null || spec.waypoints().isEmpty()) {
            return DegradedData.live(Optional.empty());
        }
        return createAndLaunchWithRegistration(spec, spec.droneRegistration(), true);
    }

    private DegradedData<Optional<LaunchedDemoFlightVm>> createAndLaunchWithRegistration(
            DemoFlightLaunchSpec spec,
            String droneRegistration,
            boolean allowExternalDeviceFallback) {
        String createdFlightId = null;
        try {
            String droneId = ensureDemoDrone(droneRegistration, spec.departureHubId());
            if (droneId == null || droneId.isBlank()) {
                log.warn("Could not provision demo drone {} at hub {}", droneRegistration, spec.departureHubId());
                return DegradedData.unavailable("drone");
            }

            String flightNumber = spec.flightNumberPrefix() + "-"
                    + String.format(Locale.US, "%04d", ThreadLocalRandom.current().nextInt(1000, 9999));
            FlightClientVm created = createFlight(spec, droneId, flightNumber);
            if (created == null || created.id() == null || created.id().isBlank()) {
                return DegradedData.unavailable("flight");
            }

            String flightId = created.id();
            createdFlightId = flightId;
            overrideFeasibility(flightId);

            String sessionId = bootstrapSimulationSession(spec, flightId, droneRegistration, droneId,
                    allowExternalDeviceFallback);
            if (EXTERNAL_DEVICE_RETRY_SENTINEL.equals(sessionId)) {
                cleanupClient.abortFlightIfNonTerminal(flightId);
                createdFlightId = null;
                String fallbackReg = droneRegistration + "-SIM";
                log.info("Demo drone {} ({}) has an active external device; retrying simulation with virtual drone {}",
                        droneRegistration, droneId, fallbackReg);
                return createAndLaunchWithRegistration(spec, fallbackReg, false);
            }

            log.info("Launched real 4D Foresight demo flight {} (id={}, drone={}, simSession={})",
                    created.flightNumber(), flightId, droneId, sessionId);
            return DegradedData.live(Optional.of(new LaunchedDemoFlightVm(
                    flightId,
                    created.flightNumber() != null ? created.flightNumber() : flightNumber,
                    droneId,
                    spec.departureHubId(),
                    sessionId)));
        } catch (Exception ex) {
            if (createdFlightId != null) {
                cleanupClient.abortFlightIfNonTerminal(createdFlightId);
            }
            degradationTracker.recordFailure("demo-launch", "createAndLaunchDemoFlight", ex);
            return DegradedData.unavailable("demo-launch");
        }
    }

    private static final String EXTERNAL_DEVICE_RETRY_SENTINEL = "__RETRY_VIRTUAL_DRONE__";

    private FlightClientVm createFlight(DemoFlightLaunchSpec spec, String droneId, String flightNumber) {
        ZonedDateTime depTime = ZonedDateTime.now();
        ZonedDateTime arrTime = depTime.plusMinutes(25);
        List<Map<String, Object>> waypointPayloads = new ArrayList<>();
        for (int i = 0; i < spec.waypoints().size(); i++) {
            RoutePointVm pt = spec.waypoints().get(i);
            Map<String, Object> wp = new LinkedHashMap<>();
            wp.put("sequence", i + 1);
            wp.put("name", "WP-" + (i + 1));
            wp.put("latitude", pt.lat());
            wp.put("longitude", pt.lon());
            wp.put("altitude", pt.alt());
            waypointPayloads.add(wp);
        }

        Map<String, Object> flightBody = new LinkedHashMap<>();
        flightBody.put("flightNumber", flightNumber);
        flightBody.put("droneId", droneId);
        flightBody.put("departureHubId", spec.departureHubId());
        flightBody.put("arrivalHubId", spec.arrivalHubId());
        flightBody.put("pilotId", "PLT-DEMO-FS");
        flightBody.put("scheduledDeparture", depTime.toString());
        flightBody.put("scheduledArrival", arrTime.toString());
        flightBody.put("cruisingAltitudeM", spec.cruisingAltitudeM());
        if (spec.priority() != null) {
            flightBody.put("priority", spec.priority());
        }
        flightBody.put("notes", "4D Foresight live conflict demonstration flight");
        flightBody.put("waypoints", waypointPayloads);

        return restClient.post()
                .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights")
                .headers(authHeaderSupport.systemAuthHeaders())
                .contentType(MediaType.APPLICATION_JSON)
                .body(flightBody)
                .retrieve()
                .body(FlightClientVm.class);
    }

    private void overrideFeasibility(String flightId) {
        Map<String, Object> overrideBody = Map.of(
                "reason", "FORESIGHT_4D_DEMO: Authorized controlled 4D converging traffic scenario",
                "approvedBy", "FORESIGHT-ATC-DEMO");
        restClient.post()
                .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights/{id}/feasibility/override", flightId)
                .headers(authHeaderSupport.systemAuthHeaders())
                .contentType(MediaType.APPLICATION_JSON)
                .body(overrideBody)
                .retrieve()
                .toBodilessEntity();
    }

    private String bootstrapSimulationSession(
            DemoFlightLaunchSpec spec,
            String flightId,
            String droneRegistration,
            String droneId,
            boolean allowExternalDeviceFallback) {
        try {
            Map<String, Object> simBody = new LinkedHashMap<>();
            simBody.put("flightId", flightId);
            simBody.put("speed", spec.speedMps());
            simBody.put("timeScale", 1.0);
            simBody.put("initialBattery", 100.0);
            simBody.put("tickRate", 1.0);
            SimulationSessionClientVm sim = restClient.post()
                    .uri(serviceUrlConfig.getSimulationUrl() + "/api/v1/simulation/sessions")
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(simBody)
                    .retrieve()
                    .body(SimulationSessionClientVm.class);
            return sim != null ? sim.id() : null;
        } catch (Exception simEx) {
            String errDetail = (simEx instanceof RestClientResponseException rre
                    ? rre.getResponseBodyAsString()
                    : "") + " " + simEx.getMessage();
            if (allowExternalDeviceFallback && errDetail.contains("SIMULATION_BLOCKED_EXTERNAL_DEVICE")) {
                return EXTERNAL_DEVICE_RETRY_SENTINEL;
            }
            degradationTracker.recordFailure("simulation", "createSimulationSession", simEx);
            return findActiveSimulationSessionId(flightId);
        }
    }

    private String ensureDemoDrone(String registrationNumber, String hubId) {
        for (DroneClientVm existing : cleanupClient.searchDrones(registrationNumber)) {
            if (existing != null && existing.id() != null
                    && registrationNumber.equalsIgnoreCase(existing.registrationNumber())) {
                cleanupClient.stopSimulationSessionsByDrones(Set.of(existing.id()));
                cleanupClient.cancelNonTerminalFlightsByDrone(existing.id());
                cleanupClient.resetDemoDroneToHub(existing.id(), hubId);
                return existing.id();
            }
        }

        Map<String, Object> createBody = new LinkedHashMap<>();
        createBody.put("registrationNumber", registrationNumber);
        createBody.put("manufacturer", "DJI");
        createBody.put("model", "Matrice 350 RTK");
        createBody.put("ownerId", resolveActiveOwnerId());
        createBody.put("homeHubId", hubId);
        createBody.put("currentHubId", hubId);
        createBody.put("batteryCapacityWh", 588.0);
        createBody.put("maxPayload", 2.7);
        createBody.put("currentBatteryPct", 100.0);
        createBody.put("hoverPowerW", 340.0);
        createBody.put("cruisePowerW", 275.0);
        createBody.put("cruiseSpeedMs", 16.0);
        createBody.put("batteryHealthPct", 99.0);
        createBody.put("windToleranceMs", 12.0);
        createBody.put("maxFlightTimeMin", 55);
        createBody.put("maxRangeM", 25000.0);

        try {
            DroneClientVm created = restClient.post()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones")
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(createBody)
                    .retrieve()
                    .body(DroneClientVm.class);
            if (created != null && created.id() != null && !created.id().isBlank()) {
                return created.id();
            }
        } catch (Exception ex) {
            degradationTracker.recordFailure("drone", "createDemoDrone", ex);
        }

        for (DroneClientVm retryMatch : cleanupClient.searchDrones(registrationNumber)) {
            if (retryMatch != null && retryMatch.id() != null
                    && registrationNumber.equalsIgnoreCase(retryMatch.registrationNumber())) {
                cleanupClient.resetDemoDroneToHub(retryMatch.id(), hubId);
                return retryMatch.id();
            }
        }
        return null;
    }

    private String resolveActiveOwnerId() {
        DegradedData<List<DroneClientVm>> drones = flightOpsClient.fetchAllDrones();
        if (drones.isAvailable()) {
            for (DroneClientVm d : drones.data()) {
                if (d != null && d.ownerId() != null && !d.ownerId().isBlank()) {
                    return d.ownerId();
                }
            }
        }
        return DEFAULT_DEMO_OWNER_ID;
    }

    private String findActiveSimulationSessionId(String flightId) {
        try {
            SimulationSessionListClientVm list = restClient.get()
                    .uri(serviceUrlConfig.getSimulationUrl()
                            + "/api/v1/simulation/sessions?limit=5&flightId={flightId}", flightId)
                    .headers(authHeaderSupport.systemAuthHeaders())
                    .retrieve()
                    .body(SimulationSessionListClientVm.class);
            if (list != null && list.items() != null) {
                for (SimulationSessionClientVm s : list.items()) {
                    if (s != null && s.id() != null
                            && ("running".equalsIgnoreCase(s.status()) || "paused".equalsIgnoreCase(s.status()))) {
                        return s.id();
                    }
                }
            }
        } catch (Exception ex) {
            degradationTracker.recordFailure("simulation", "findActiveSimulationSession", ex);
        }
        return null;
    }
}
