package com.utm.intelligence.service.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.commonlibrary.service.SystemTokenService;
import com.utm.intelligence.config.ServiceUrlConfig;
import com.utm.intelligence.viewmodel.client.AdsbAircraftClientVm;
import com.utm.intelligence.viewmodel.client.AdsbResponseClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceZoneClientVm;
import com.utm.intelligence.viewmodel.client.AirspaceZoneListClientVm;
import com.utm.intelligence.viewmodel.client.AlertClientVm;
import com.utm.intelligence.viewmodel.client.ConflictClientVm;
import com.utm.intelligence.viewmodel.client.DemoFlightLaunchSpec;
import com.utm.intelligence.viewmodel.client.DroneClientVm;
import com.utm.intelligence.viewmodel.client.DroneListClientVm;
import com.utm.intelligence.viewmodel.client.EmergencyIncidentClientVm;
import com.utm.intelligence.viewmodel.client.EmergencyPageClientVm;
import com.utm.intelligence.viewmodel.client.FlightClientVm;
import com.utm.intelligence.viewmodel.client.FlightListClientVm;
import com.utm.intelligence.viewmodel.client.HubClientVm;
import com.utm.intelligence.viewmodel.client.HubListClientVm;
import com.utm.intelligence.viewmodel.client.LaunchedDemoFlightVm;
import com.utm.intelligence.viewmodel.client.MetarReportClientVm;
import com.utm.intelligence.viewmodel.client.NotamItemClientVm;
import com.utm.intelligence.viewmodel.client.NotamResponseClientVm;
import com.utm.intelligence.viewmodel.client.RoutePointVm;
import com.utm.intelligence.viewmodel.client.SimulationSessionClientVm;
import com.utm.intelligence.viewmodel.client.SimulationSessionListClientVm;
import com.utm.intelligence.viewmodel.client.TelemetryClientVm;
import com.utm.intelligence.viewmodel.client.WeatherGoNoGoClientVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

@Service
@Slf4j
public class IntelligenceInteropClientServiceImpl implements IntelligenceInteropClientService {

    private static final String DEFAULT_DEMO_OWNER_ID = "f110bb18-c585-459d-adc2-d3f023c93aa3";
    private static final long AIRSPACE_ZONES_CACHE_TTL_MS = 30_000L;
    private static final long METAR_CACHE_TTL_MS = 60_000L;

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final ObjectProvider<SystemTokenService> systemTokenServiceProvider;
    private final ObjectMapper objectMapper;
    private volatile CachedList<AirspaceZoneClientVm> cachedAirspaceZones;
    private volatile CachedList<MetarReportClientVm> cachedMetarReports;

    public IntelligenceInteropClientServiceImpl(RestClient restClient, ServiceUrlConfig serviceUrlConfig) {
        this(restClient, serviceUrlConfig, null, null);
    }

    @Autowired
    public IntelligenceInteropClientServiceImpl(
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            ObjectProvider<SystemTokenService> systemTokenServiceProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.systemTokenServiceProvider = systemTokenServiceProvider;
        this.objectMapper = objectMapperProvider != null
                ? objectMapperProvider.getIfAvailable(() -> CommonJacksonConfig.SHARED_MAPPER)
                : CommonJacksonConfig.SHARED_MAPPER;
    }

    private Consumer<HttpHeaders> systemAuthHeaders() {
        return headers -> {
            if (systemTokenServiceProvider != null) {
                SystemTokenService svc = systemTokenServiceProvider.getIfAvailable();
                if (svc != null) {
                    String token = svc.getSystemToken();
                    if (token != null && !token.isBlank()) {
                        headers.setBearerAuth(token);
                    }
                }
            }
        };
    }

    @Override
    public Optional<FlightClientVm> getFlightById(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(restClient.get()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights/{id}", flightId.trim())
                    .retrieve()
                    .body(FlightClientVm.class));
        } catch (Exception ex) {
            log.warn("Intelligence failed to fetch flight {}: {}", flightId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<FlightClientVm> getFlights(String status, String hubId) {
        try {
            StringBuilder uri = new StringBuilder(serviceUrlConfig.getFlightUrl() + "/api/v1/flights?limit=100");
            if (status != null && !status.isBlank()) {
                uri.append("&status=").append(status.trim());
            }
            if (hubId != null && !hubId.isBlank()) {
                uri.append("&hubId=").append(hubId.trim());
            }
            FlightListClientVm res = restClient.get().uri(uri.toString()).retrieve().body(FlightListClientVm.class);
            return res != null && res.items() != null ? res.items() : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("Intelligence failed to list flights: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public Optional<HubClientVm> getHubById(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(restClient.get()
                    .uri(serviceUrlConfig.getHubUrl() + "/api/v1/hubs/{id}", hubId.trim())
                    .retrieve()
                    .body(HubClientVm.class));
        } catch (Exception ex) {
            log.debug("Failed to fetch hub {}: {}", hubId.trim(), ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<HubClientVm> getAllHubs() {
        try {
            HubListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getHubUrl() + "/api/v1/hubs?limit=0")
                    .retrieve()
                    .body(HubListClientVm.class);
            return res != null && res.items() != null ? res.items() : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("Intelligence failed to list hubs: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public List<DroneClientVm> getAllDrones() {
        try {
            DroneListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones?limit=0")
                    .retrieve()
                    .body(DroneListClientVm.class);
            return res != null && res.items() != null ? res.items() : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("Intelligence failed to list drones: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public Optional<TelemetryClientVm> getLatestTelemetryByFlight(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/{id}/latest", flightId.trim())
                    .retrieve()
                    .body(TelemetryClientVm.class));
        } catch (Exception ex) {
            log.debug("No latest telemetry available for flight {}: {}", flightId.trim(), ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<TelemetryClientVm> getActiveTelemetry() {
        try {
            List<TelemetryClientVm> res = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/active")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            return res != null ? res : Collections.emptyList();
        } catch (Exception ex) {
            log.debug("Failed to batch-fetch active telemetry in intelligence: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public Optional<WeatherGoNoGoClientVm> getWeatherGoNoGo(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(restClient.get()
                    .uri(serviceUrlConfig.getWeatherAisUrl() + "/api/v1/weather/go-no-go/{hubId}", hubId.trim())
                    .retrieve()
                    .body(WeatherGoNoGoClientVm.class));
        } catch (Exception ex) {
            log.debug("Failed to fetch weather Go/No-Go for hub {}: {}", hubId.trim(), ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<AdsbAircraftClientVm> getAdsbAircraft() {
        try {
            AdsbResponseClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getWeatherAisUrl() + "/api/v1/adsb/aircraft")
                    .retrieve()
                    .body(AdsbResponseClientVm.class);
            return res != null && res.aircraft() != null ? res.aircraft() : Collections.emptyList();
        } catch (Exception ex) {
            log.debug("Failed to fetch ADS-B aircraft in intelligence: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public List<NotamItemClientVm> getNotams() {
        try {
            NotamResponseClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getWeatherAisUrl() + "/api/v1/notam")
                    .retrieve()
                    .body(NotamResponseClientVm.class);
            return res != null && res.items() != null ? res.items() : Collections.emptyList();
        } catch (Exception ex) {
            log.debug("Failed to fetch NOTAMs in intelligence: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public Optional<AirspaceCheckPathClientVm> checkAirspacePath(List<RoutePointVm> points) {
        if (points == null || points.size() < 2) {
            return Optional.empty();
        }
        try {
            List<Map<String, Double>> pathPoints = points.stream()
                    .map(p -> Map.of("lat", p.lat(), "lon", p.lon(), "alt", p.alt()))
                    .toList();
            return Optional.ofNullable(restClient.post()
                    .uri(serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check-path")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("points", pathPoints))
                    .retrieve()
                    .body(AirspaceCheckPathClientVm.class));
        } catch (Exception ex) {
            log.warn("Intelligence failed to check airspace path: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<AirspaceZoneClientVm> getActiveAirspaceZones() {
        long nowMs = System.currentTimeMillis();
        CachedList<AirspaceZoneClientVm> snapshot = cachedAirspaceZones;
        if (snapshot != null && nowMs - snapshot.fetchedAtMs() < AIRSPACE_ZONES_CACHE_TTL_MS) {
            return snapshot.items();
        }
        try {
            AirspaceZoneListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/zones?status=active&limit=100")
                    .retrieve()
                    .body(AirspaceZoneListClientVm.class);
            List<AirspaceZoneClientVm> items = res != null && res.items() != null
                    ? List.copyOf(res.items())
                    : Collections.emptyList();
            cachedAirspaceZones = new CachedList<>(items, System.currentTimeMillis());
            return items;
        } catch (Exception ex) {
            log.debug("Failed to fetch active airspace zones in intelligence: {}", ex.getMessage());
            return snapshot != null ? snapshot.items() : Collections.emptyList();
        }
    }

    @Override
    public List<MetarReportClientVm> getMetarReports() {
        long nowMs = System.currentTimeMillis();
        CachedList<MetarReportClientVm> snapshot = cachedMetarReports;
        if (snapshot != null && nowMs - snapshot.fetchedAtMs() < METAR_CACHE_TTL_MS) {
            return snapshot.items();
        }
        try {
            List<MetarReportClientVm> res = restClient.get()
                    .uri(serviceUrlConfig.getWeatherAisUrl() + "/api/v1/weather/metar")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            List<MetarReportClientVm> items = res != null ? List.copyOf(res) : Collections.emptyList();
            cachedMetarReports = new CachedList<>(items, System.currentTimeMillis());
            return items;
        } catch (Exception ex) {
            log.debug("Failed to fetch METAR reports in intelligence: {}", ex.getMessage());
            return snapshot != null ? snapshot.items() : Collections.emptyList();
        }
    }

    @Override
    public List<ConflictClientVm> getActiveConflicts() {
        try {
            List<ConflictClientVm> res = restClient.get()
                    .uri(serviceUrlConfig.getConflictUrl() + "/api/v1/conflicts/active")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            return res != null ? res : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("Intelligence failed to list active conflicts: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public List<EmergencyIncidentClientVm> getEmergencyIncidents(boolean activeOnly) {
        try {
            if (activeOnly) {
                List<EmergencyIncidentClientVm> list = restClient.get()
                        .uri(serviceUrlConfig.getEmergencyUrl() + "/api/v1/emergency/incidents/active")
                        .retrieve()
                        .body(new ParameterizedTypeReference<>() {
                        });
                return list != null ? list : Collections.emptyList();
            }
            EmergencyPageClientVm page = restClient.get()
                    .uri(serviceUrlConfig.getEmergencyUrl() + "/api/v1/emergency/incidents?limit=25")
                    .retrieve()
                    .body(EmergencyPageClientVm.class);
            return page != null && page.items() != null ? page.items() : new ArrayList<>();
        } catch (Exception ex) {
            log.warn("Intelligence failed to list emergency incidents: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public Map<String, Object> getFleetOverview() {
        try {
            Map<String, Object> map = restClient.get()
                    .uri(serviceUrlConfig.getFleetUrl() + "/api/v1/fleet/overview")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            return map != null ? map : Map.of("status", "unavailable");
        } catch (Exception ex) {
            return Map.of("status", "unavailable");
        }
    }

    @Override
    public Optional<LaunchedDemoFlightVm> createAndLaunchDemoFlight(DemoFlightLaunchSpec spec) {
        if (spec == null || spec.departureHubId() == null || spec.arrivalHubId() == null
                || spec.waypoints() == null || spec.waypoints().isEmpty()) {
            return Optional.empty();
        }
        return createAndLaunchDemoFlightWithRegistration(spec, spec.droneRegistration(), true);
    }

    private Optional<LaunchedDemoFlightVm> createAndLaunchDemoFlightWithRegistration(
            DemoFlightLaunchSpec spec,
            String droneRegistration,
            boolean allowExternalDeviceFallback) {
        String createdFlightId = null;
        try {
            String droneId = ensureDemoDrone(droneRegistration, spec.departureHubId());
            if (droneId == null || droneId.isBlank()) {
                log.warn("Could not provision demo drone {} at hub {}", droneRegistration, spec.departureHubId());
                return Optional.empty();
            }

            String flightNumber = spec.flightNumberPrefix() + "-"
                    + String.format(Locale.US, "%04d", ThreadLocalRandom.current().nextInt(1000, 9999));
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

            FlightClientVm created = restClient.post()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights")
                    .headers(systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(flightBody)
                    .retrieve()
                    .body(FlightClientVm.class);
            if (created == null || created.id() == null || created.id().isBlank()) {
                return Optional.empty();
            }

            String flightId = created.id();
            createdFlightId = flightId;
            Map<String, Object> overrideBody = Map.of(
                    "reason", "FORESIGHT_4D_DEMO: Authorized controlled 4D converging traffic scenario",
                    "approvedBy", "FORESIGHT-ATC-DEMO");
            restClient.post()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights/{id}/feasibility/override", flightId)
                    .headers(systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(overrideBody)
                    .retrieve()
                    .toBodilessEntity();

            String sessionId = null;
            try {
                Map<String, Object> simBody = new LinkedHashMap<>();
                simBody.put("flightId", flightId);
                simBody.put("speed", spec.speedMps());
                simBody.put("timeScale", 1.0);
                simBody.put("initialBattery", 100.0);
                simBody.put("tickRate", 1.0);

                SimulationSessionClientVm sim = restClient.post()
                        .uri(serviceUrlConfig.getSimulationUrl() + "/api/v1/simulation/sessions")
                        .headers(systemAuthHeaders())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(simBody)
                        .retrieve()
                        .body(SimulationSessionClientVm.class);
                if (sim != null) {
                    sessionId = sim.id();
                }
            } catch (Exception simEx) {
                String errDetail = (simEx instanceof RestClientResponseException rre
                        ? rre.getResponseBodyAsString()
                        : "") + " " + String.valueOf(simEx.getMessage());
                if (allowExternalDeviceFallback && errDetail.contains("SIMULATION_BLOCKED_EXTERNAL_DEVICE")) {
                    abortFlightIfNonTerminal(flightId);
                    createdFlightId = null;
                    String fallbackReg = droneRegistration + "-SIM";
                    log.info("Demo drone {} ({}) has an active external device; retrying simulation with virtual drone {}",
                            droneRegistration, droneId, fallbackReg);
                    return createAndLaunchDemoFlightWithRegistration(spec, fallbackReg, false);
                }
                log.debug("Direct simulation session bootstrap for demo flight {} fell back to active lookup: {}",
                        flightId, simEx.getMessage());
                sessionId = findActiveSimulationSessionId(flightId);
            }

            log.info("Launched real 4D Foresight demo flight {} (id={}, drone={}, simSession={})",
                    created.flightNumber(), flightId, droneId, sessionId);
            return Optional.of(new LaunchedDemoFlightVm(
                    flightId,
                    created.flightNumber() != null ? created.flightNumber() : flightNumber,
                    droneId,
                    spec.departureHubId(),
                    sessionId));
        } catch (Exception ex) {
            if (createdFlightId != null) {
                abortFlightIfNonTerminal(createdFlightId);
            }
            log.error("Failed to create and launch 4D Foresight demo flight {}: {}",
                    spec.flightNumberPrefix(), ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public boolean sendDroneCommand(
            String droneId,
            String flightId,
            String commandType,
            int priority,
            Map<String, Object> parameters) {
        if (droneId == null || droneId.isBlank() || commandType == null || commandType.isBlank()) {
            return false;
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
                    .headers(systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cmdBody)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Dispatched Foresight resolution C2 command {} to drone {} (flight={})",
                    commandType, droneId, flightId);
            return true;
        } catch (Exception ex) {
            log.warn("Failed to send C2 command {} to drone {}: {}", commandType, droneId, ex.getMessage());
            return false;
        }
    }

    @Override
    public void resolveConflictsForFlight(String flightId, String strategy, Map<String, Object> actions) {
        resolveConflictsForFlight(flightId, null, strategy, actions);
    }

    @Override
    public void resolveConflictsForFlight(
            String flightId,
            String partnerFlightId,
            String strategy,
            Map<String, Object> actions) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        try {
            resolveConflictsForFlightFromList(
                    flightId, partnerFlightId, strategy, actions, getActiveConflicts(), true, true);
        } catch (Exception ex) {
            log.debug("Failed to scan conflicts for flight {}: {}", flightId.trim(), ex.getMessage());
        }
    }

    private void resolveConflictsForFlightFromList(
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
                        .headers(systemAuthHeaders())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .toBodilessEntity();
            } catch (Exception inner) {
                log.debug("Could not resolve tactical conflict {}: {}", c.id(), inner.getMessage());
            }
        }
    }

    @Override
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

        List<FlightClientVm> candidateFlights = getFlights(null, null);
        for (FlightClientVm f : candidateFlights) {
            if (f != null && f.id() != null && f.flightNumber() != null
                    && f.flightNumber().toUpperCase(Locale.ROOT).startsWith("FL-DEMO-")) {
                targetFlightIds.add(f.id());
                if (f.droneId() != null && f.departureHubId() != null) {
                    targetDrones.putIfAbsent(f.droneId(), f.departureHubId());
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
            List<ConflictClientVm> activeConflicts = getActiveConflicts();
            Map<String, Object> resetActions = Map.of("reason", "4D Foresight demo reset");
            for (String flightId : targetFlightIds) {
                resolveConflictsForFlightFromList(
                        flightId, null, "auto_cleared", resetActions, activeConflicts, false, false);
            }
        }

        resolveAlertsForDemoTargets(targetFlightIds, targetDrones.keySet());
        resolveEmergenciesForDemoTargets(targetFlightIds, targetDrones.keySet());
    }

    private String ensureDemoDrone(String registrationNumber, String hubId) {
        List<DroneClientVm> matches = searchDrones(registrationNumber);
        for (DroneClientVm existing : matches) {
            if (existing != null && existing.id() != null
                    && registrationNumber.equalsIgnoreCase(existing.registrationNumber())) {
                stopSimulationSessionsByDrones(Set.of(existing.id()));
                cancelNonTerminalFlightsByDrone(existing.id());
                resetDemoDroneToHub(existing.id(), hubId);
                return existing.id();
            }
        }

        String ownerId = resolveActiveOwnerId();
        Map<String, Object> createBody = new LinkedHashMap<>();
        createBody.put("registrationNumber", registrationNumber);
        createBody.put("manufacturer", "DJI");
        createBody.put("model", "Matrice 350 RTK");
        createBody.put("ownerId", ownerId);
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
                    .headers(systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(createBody)
                    .retrieve()
                    .body(DroneClientVm.class);
            if (created != null && created.id() != null && !created.id().isBlank()) {
                return created.id();
            }
        } catch (Exception ex) {
            log.debug("Initial POST /drones for {} encountered {}, re-checking registry",
                    registrationNumber, ex.getMessage());
        }

        for (DroneClientVm retryMatch : searchDrones(registrationNumber)) {
            if (retryMatch != null && retryMatch.id() != null
                    && registrationNumber.equalsIgnoreCase(retryMatch.registrationNumber())) {
                resetDemoDroneToHub(retryMatch.id(), hubId);
                return retryMatch.id();
            }
        }
        return null;
    }

    private String resolveActiveOwnerId() {
        for (DroneClientVm d : getAllDrones()) {
            if (d != null && d.ownerId() != null && !d.ownerId().isBlank()) {
                return d.ownerId();
            }
        }
        return DEFAULT_DEMO_OWNER_ID;
    }

    private List<DroneClientVm> searchDrones(String search) {
        try {
            DroneListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones?limit=20&search={search}", search)
                    .headers(systemAuthHeaders())
                    .retrieve()
                    .body(DroneListClientVm.class);
            return res != null && res.items() != null ? res.items() : Collections.emptyList();
        } catch (Exception ex) {
            log.debug("Failed to search drones with query '{}': {}", search, ex.getMessage());
            return Collections.emptyList();
        }
    }

    private void cancelNonTerminalFlightsByDrone(String droneId) {
        try {
            FlightListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights?limit=20&droneId={droneId}", droneId)
                    .headers(systemAuthHeaders())
                    .retrieve()
                    .body(FlightListClientVm.class);
            if (res == null || res.items() == null) {
                return;
            }
            for (FlightClientVm f : res.items()) {
                if (f != null && f.id() != null) {
                    stopSimulationSessionsByFlight(f.id());
                    abortFlightIfNonTerminal(f.id());
                }
            }
        } catch (Exception ex) {
            log.debug("Could not clean up flights for demo drone {}: {}", droneId, ex.getMessage());
        }
    }

    private String findActiveSimulationSessionId(String flightId) {
        try {
            SimulationSessionListClientVm list = restClient.get()
                    .uri(serviceUrlConfig.getSimulationUrl()
                            + "/api/v1/simulation/sessions?limit=5&flightId={flightId}", flightId)
                    .headers(systemAuthHeaders())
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
            log.debug("Could not lookup active simulation session for flight {}: {}", flightId, ex.getMessage());
        }
        return null;
    }

    private void stopSimulationSessionsByFlight(String flightId) {
        try {
            SimulationSessionListClientVm list = restClient.get()
                    .uri(serviceUrlConfig.getSimulationUrl()
                            + "/api/v1/simulation/sessions?limit=10&flightId={flightId}", flightId)
                    .headers(systemAuthHeaders())
                    .retrieve()
                    .body(SimulationSessionListClientVm.class);
            if (list == null || list.items() == null) {
                return;
            }
            for (SimulationSessionClientVm s : list.items()) {
                if (s != null && s.id() != null
                        && ("running".equalsIgnoreCase(s.status()) || "paused".equalsIgnoreCase(s.status()))) {
                    try {
                        restClient.post()
                                .uri(serviceUrlConfig.getSimulationUrl()
                                        + "/api/v1/simulation/sessions/{id}/stop", s.id())
                                .headers(systemAuthHeaders())
                                .retrieve()
                                .toBodilessEntity();
                    } catch (Exception ex) {
                        log.debug("Could not stop simulation session {}: {}", s.id(), ex.getMessage());
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("Could not stop simulation sessions for flight {}: {}", flightId, ex.getMessage());
        }
    }

    private void stopSimulationSessionsByDrones(Set<String> droneIds) {
        if (droneIds == null || droneIds.isEmpty()) {
            return;
        }
        try {
            List<SimulationSessionClientVm> active = restClient.get()
                    .uri(serviceUrlConfig.getSimulationUrl() + "/api/v1/simulation/sessions/active")
                    .headers(systemAuthHeaders())
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (active == null) {
                return;
            }
            for (SimulationSessionClientVm s : active) {
                if (s != null && s.id() != null && s.droneId() != null && droneIds.contains(s.droneId())) {
                    try {
                        restClient.post()
                                .uri(serviceUrlConfig.getSimulationUrl()
                                        + "/api/v1/simulation/sessions/{id}/stop", s.id())
                                .headers(systemAuthHeaders())
                                .retrieve()
                                .toBodilessEntity();
                    } catch (Exception ex) {
                        log.debug("Could not stop simulation session {}: {}", s.id(), ex.getMessage());
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("Could not query active simulation sessions for drones {}: {}", droneIds, ex.getMessage());
        }
    }

    private void abortFlightIfNonTerminal(String flightId) {
        try {
            FlightClientVm flight = getFlightById(flightId).orElse(null);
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
                    .headers(systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("reason", "4D Foresight demo scenario reset"))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.debug("Could not abort demo flight {}: {}", flightId, ex.getMessage());
        }
    }

    private void resetDemoDroneToHub(String droneId, String hubId) {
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
                    .headers(systemAuthHeaders())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(resetPayload)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.debug("Could not reset demo drone {} to hub {}: {}", droneId, hubId, ex.getMessage());
        }
    }

    private Set<String> findFlightIdsByDrone(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Collections.emptySet();
        }
        try {
            FlightListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights?limit=30&droneId={droneId}", droneId)
                    .headers(systemAuthHeaders())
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
            log.debug("Failed to list flights for drone {}: {}", droneId, ex.getMessage());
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
                    .headers(systemAuthHeaders())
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
                boolean matchesFlight = flightIds != null && alert.flightId() != null
                        && flightIds.contains(alert.flightId());
                boolean matchesDrone = droneIds != null && alert.droneId() != null
                        && droneIds.contains(alert.droneId());
                if (matchesFlight || matchesDrone) {
                    try {
                        restClient.post()
                                .uri(serviceUrlConfig.getAlertUrl() + "/api/v1/alerts/{id}/resolve", alert.id())
                                .headers(systemAuthHeaders())
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(Map.of("resolutionNotes", "4D Foresight demo scenario reset"))
                                .retrieve()
                                .toBodilessEntity();
                    } catch (Exception ex) {
                        log.debug("Could not resolve demo alert {}: {}", alert.id(), ex.getMessage());
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("Could not resolve demo alerts: {}", ex.getMessage());
        }
    }

    private void resolveEmergenciesForDemoTargets(Set<String> flightIds, Set<String> droneIds) {
        try {
            List<EmergencyIncidentClientVm> activeIncidents = restClient.get()
                    .uri(serviceUrlConfig.getEmergencyUrl() + "/api/v1/emergency/incidents/active")
                    .headers(systemAuthHeaders())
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
                                .headers(systemAuthHeaders())
                                .contentType(MediaType.APPLICATION_JSON)
                                .body(Map.of("resolutionNotes", "4D Foresight demo scenario reset"))
                                .retrieve()
                                .toBodilessEntity();
                    } catch (Exception ex) {
                        log.debug("Could not resolve demo emergency incident {}: {}",
                                incident.id(), ex.getMessage());
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("Could not resolve demo emergency incidents: {}", ex.getMessage());
        }
    }

    private record CachedList<T>(List<T> items, long fetchedAtMs) {
    }
}
