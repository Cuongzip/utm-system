package com.utm.emergency.application;

import com.utm.emergency.api.viewmodel.client.DroneBriefVm;
import com.utm.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.emergency.api.viewmodel.client.HubLocationVm;
import com.utm.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.emergency.domain.model.EmergencyDomainModels.PhysicsEnergyResult;
import com.utm.emergency.domain.model.EmergencyDomainModels.Waypoint3D;
import com.utm.emergency.infrastructure.client.DroneClientService;
import com.utm.emergency.infrastructure.client.FlightClientService;
import com.utm.emergency.infrastructure.client.HubClientService;
import com.utm.emergency.infrastructure.client.TelemetryClientService;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
}
