package com.utm.safety.emergency.application;

import com.utm.safety.emergency.api.viewmodel.client.DroneBriefVm;
import com.utm.safety.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.safety.emergency.api.viewmodel.client.HubLocationVm;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.DroneEnergyProfile;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.PhysicsEnergyResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.Waypoint3D;
import com.utm.safety.emergency.infrastructure.client.DroneClientService;
import com.utm.safety.emergency.infrastructure.client.FlightClientService;
import com.utm.safety.emergency.infrastructure.client.HubClientService;
import com.utm.safety.emergency.infrastructure.client.TelemetryClientService;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Slf4j
public final class EmergencyExecutionCache {

    public record DiversionSelection(
            HubLocationVm hub,
            PhysicsEnergyResult energy,
            boolean airspaceVerified,
            List<Waypoint3D> verifiedWaypoints) {
    }

    private final FlightClientService flightClient;
    private final HubClientService hubClient;
    private final DroneClientService droneClient;
    private final TelemetryClientService telemetryClient;

    private final Map<String, Optional<FlightSummaryVm>> flights = new HashMap<>();
    private final Map<String, Optional<HubLocationVm>> hubs = new HashMap<>();
    private final Map<String, Optional<DroneBriefVm>> drones = new HashMap<>();
    private final Map<String, Optional<TelemetryStreamVm>> latestTelemetry = new HashMap<>();
    private List<HubLocationVm> activeHubs;
    private boolean activeHubsLoaded;
    private DiversionSelection selectedDiversion;

    public EmergencyExecutionCache(
            FlightSummaryVm preloadedFlight,
            FlightClientService flightClient,
            HubClientService hubClient,
            DroneClientService droneClient,
            TelemetryClientService telemetryClient) {
        this.flightClient = flightClient;
        this.hubClient = hubClient;
        this.droneClient = droneClient;
        this.telemetryClient = telemetryClient;
        if (preloadedFlight != null && preloadedFlight.id() != null && !preloadedFlight.id().isBlank()) {
            flights.put(preloadedFlight.id(), Optional.of(preloadedFlight));
        }
    }

    public DiversionSelection getSelectedDiversion() {
        return selectedDiversion;
    }

    public void setSelectedDiversion(DiversionSelection selectedDiversion) {
        this.selectedDiversion = selectedDiversion;
    }

    public Optional<FlightSummaryVm> getFlight(String flightId) {
        if (flightClient == null || flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }
        return flights.computeIfAbsent(flightId, id -> {
            Optional<FlightSummaryVm> res = flightClient.getFlightById(id);
            return res != null ? res : Optional.empty();
        });
    }

    public Optional<HubLocationVm> getHub(String hubId) {
        if (hubClient == null || hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }
        return hubs.computeIfAbsent(hubId, id -> {
            if (activeHubsLoaded && activeHubs != null) {
                for (HubLocationVm h : activeHubs) {
                    if (h != null && id.equals(h.id())) {
                        return Optional.of(h);
                    }
                }
            }
            Optional<HubLocationVm> res = hubClient.getHubById(id);
            return res != null ? res : Optional.empty();
        });
    }

    public List<HubLocationVm> getActiveHubs() {
        if (!activeHubsLoaded) {
            activeHubsLoaded = true;
            activeHubs = hubClient != null ? hubClient.getActiveHubs() : List.of();
        }
        return activeHubs;
    }

    public Optional<DroneBriefVm> getDrone(String droneId) {
        if (droneClient == null || droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        return drones.computeIfAbsent(droneId, id -> {
            Optional<DroneBriefVm> res = droneClient.getDroneById(id);
            return res != null ? res : Optional.empty();
        });
    }

    public Optional<TelemetryStreamVm> getLatestTelemetry(String droneId) {
        if (telemetryClient == null || droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        return latestTelemetry.computeIfAbsent(droneId, id -> {
            Optional<TelemetryStreamVm> res = telemetryClient.getLatestByDroneId(id);
            return res != null ? res : Optional.empty();
        });
    }

    public void hydrateCoordinatesIfMissing(EmergencyIncident incident) {
        if (incident == null || (incident.getLatitude() != null && incident.getLongitude() != null)
                || telemetryClient == null || incident.getDroneId() == null || incident.getDroneId().isBlank()) return;
        try {
            getLatestTelemetry(incident.getDroneId()).ifPresent(latest -> {
                if (latest.latitude() != null && latest.longitude() != null) {
                    incident.setLatitude(latest.latitude());
                    incident.setLongitude(latest.longitude());
                    if (incident.getAltitude() == null && latest.getEffectiveAltitudeAgl() != null) {
                        incident.setAltitude(latest.getEffectiveAltitudeAgl());
                    }
                }
            });
        } catch (Exception ex) {
            log.debug("Could not hydrate incident coordinates for drone {}: {}", incident.getDroneId(), ex.getMessage());
        }
    }

    public HubLocationVm findActiveHubById(String hubId) {
        if (hubClient == null || hubId == null || hubId.isBlank()) return null;
        return getActiveHubs().stream()
                .filter(h -> h != null && hubId.equals(h.id()) && h.latitude() != null && h.longitude() != null)
                .findFirst().orElse(null);
    }

    public static DroneEnergyProfile toEnergyProfile(DroneBriefVm d) {
        return d == null ? DroneEnergyProfile.defaults() : new DroneEnergyProfile(d.batteryCapacityWh(), d.batteryHealthPct(),
                d.hoverPowerW(), d.cruisePowerW(), d.cruiseSpeedMs(), d.windToleranceMs());
    }

    public static List<Map<String, Object>> serializeWaypoints(List<Waypoint3D> pts) {
        List<Map<String, Object>> list = new ArrayList<>(pts.size());
        for (Waypoint3D pt : pts) list.add(Map.of("lat", pt.lat(), "lon", pt.lon(), "alt", pt.alt()));
        return list;
    }

    public static void attachRthRouteData(EmergencyIncident incident, String mode, List<Waypoint3D> pts) {
        Map<String, Object> data = incident.getDetectionData() != null ? new LinkedHashMap<>(incident.getDetectionData()) : new LinkedHashMap<>();
        data.put("rthMode", mode);
        data.put("backtrackWaypoints", serializeWaypoints(pts));
        incident.setDetectionData(data);
    }
}
