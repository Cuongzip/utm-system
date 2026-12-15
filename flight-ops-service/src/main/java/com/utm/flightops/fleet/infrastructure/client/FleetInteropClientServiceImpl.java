package com.utm.flightops.fleet.infrastructure.client;

import com.utm.flightops.fleet.api.FleetMissionSpi;
import com.utm.flightops.fleet.api.FleetMissionSummary;
import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.DroneListClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.HubClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.HubListClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.MissionClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.TelemetryClientVm;
import com.utm.flightops.fleet.infrastructure.config.FleetServiceUrlConfig;
import com.utm.flightops.flight.api.CreateFlightCommand;
import com.utm.flightops.flight.api.FlightBriefSummary;
import com.utm.flightops.flight.api.FlightCommandPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@Slf4j
public class FleetInteropClientServiceImpl implements FleetInteropClientService {

    private final RestClient restClient;
    private final FleetServiceUrlConfig serviceUrlConfig;
    private final ObjectProvider<FleetMissionSpi> missionSpiProvider;
    private final ObjectProvider<FlightCommandPort> flightCommandPortProvider;

    public FleetInteropClientServiceImpl(
            RestClient restClient,
            FleetServiceUrlConfig serviceUrlConfig,
            ObjectProvider<FleetMissionSpi> missionSpiProvider,
            ObjectProvider<FlightCommandPort> flightCommandPortProvider) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.missionSpiProvider = missionSpiProvider;
        this.flightCommandPortProvider = flightCommandPortProvider;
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
            log.warn("Failed to list hubs in fleet service: {}", ex.getMessage());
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
            log.warn("Failed to fetch hub {} in fleet service: {}", hubId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<DroneClientVm> getAllDrones(String hubId) {
        try {
            String uri = serviceUrlConfig.getDroneUrl() + "/api/v1/drones?limit=0"
                    + (hubId != null && !hubId.isBlank() ? "&hubId=" + hubId.trim() : "");
            DroneListClientVm res = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(DroneListClientVm.class);
            return res != null && res.items() != null ? res.items() : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("Failed to list drones in fleet service: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public Optional<DroneClientVm> getDroneById(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(restClient.get()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones/{id}?enrich=false", droneId.trim())
                    .retrieve()
                    .body(DroneClientVm.class));
        } catch (Exception ex) {
            log.warn("Failed to fetch drone {} in fleet service: {}", droneId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<MissionClientVm> getMissionsByStatus(String status) {
        FleetMissionSpi missionSpi = missionSpiProvider != null ? missionSpiProvider.getIfAvailable() : null;
        if (missionSpi == null) {
            return Collections.emptyList();
        }
        try {
            return missionSpi.getMissionsByStatus(status).stream()
                    .map(FleetInteropClientServiceImpl::toMissionClientVm)
                    .toList();
        } catch (Exception ex) {
            log.warn("Failed to list missions (status={}) in-process in fleet submodule: {}", status, ex.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public Optional<MissionClientVm> getMissionById(String missionId) {
        if (missionId == null || missionId.isBlank()) {
            return Optional.empty();
        }
        FleetMissionSpi missionSpi = missionSpiProvider != null ? missionSpiProvider.getIfAvailable() : null;
        if (missionSpi == null) {
            return Optional.empty();
        }
        try {
            return missionSpi.getMissionById(missionId.trim())
                    .map(FleetInteropClientServiceImpl::toMissionClientVm);
        } catch (Exception ex) {
            log.warn("Failed to fetch mission {} in-process in fleet submodule: {}", missionId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<Double> getLatestBatteryLevel(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        try {
            TelemetryClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/drone/{droneId}/latest", droneId.trim())
                    .retrieve()
                    .body(TelemetryClientVm.class);
            return res != null && res.batteryLevel() != null ? Optional.of(res.batteryLevel()) : Optional.empty();
        } catch (Exception ex) {
            log.debug("Battery telemetry unavailable for drone {}: {}", droneId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Map<String, Double> getActiveBatteryLevelsByDrone() {
        try {
            List<TelemetryClientVm> snapshots = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/active")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (snapshots == null || snapshots.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<String, Double> result = new LinkedHashMap<>();
            for (TelemetryClientVm item : snapshots) {
                if (item != null && item.droneId() != null && !item.droneId().isBlank() && item.batteryLevel() != null) {
                    result.putIfAbsent(item.droneId().trim(), item.batteryLevel());
                }
            }
            return result;
        } catch (Exception ex) {
            log.debug("Failed to batch-fetch active battery levels in fleet service: {}", ex.getMessage());
            return Collections.emptyMap();
        }
    }

    @Override
    public void updateDroneStatus(String droneId, String status) {
        if (droneId == null || droneId.isBlank() || status == null || status.isBlank()) {
            return;
        }
        try {
            restClient.put()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones/{id}/status", droneId.trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("status", status))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn("Failed to update drone {} status to {}: {}", droneId, status, ex.getMessage());
        }
    }

    @Override
    public void updateDroneHub(String droneId, String hubId) {
        if (droneId == null || droneId.isBlank()) {
            return;
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("currentHubId", hubId);
            restClient.put()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones/{id}/hub", droneId.trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ex) {
            log.warn("Failed to update drone {} hub to {}: {}", droneId, hubId, ex.getMessage());
        }
    }

    @Override
    public void updateMissionDrone(String missionId, String droneId) {
        if (missionId == null || missionId.isBlank()) {
            return;
        }
        FleetMissionSpi missionSpi = missionSpiProvider != null ? missionSpiProvider.getIfAvailable() : null;
        if (missionSpi == null) {
            return;
        }
        try {
            missionSpi.updateMissionDrone(missionId.trim(), droneId);
        } catch (Exception ex) {
            log.warn("Failed to update mission {} assigned drone to {} in-process: {}", missionId, droneId, ex.getMessage());
        }
    }

    @Override
    public Optional<String> createRepositioningMission(String droneId, HubClientVm sourceHub, HubClientVm targetHub) {
        if (sourceHub == null || targetHub == null) {
            return Optional.empty();
        }
        FleetMissionSpi missionSpi = missionSpiProvider != null ? missionSpiProvider.getIfAvailable() : null;
        if (missionSpi == null) {
            return Optional.empty();
        }
        try {
            return missionSpi.createRepositioningMission(
                    droneId, sourceHub.id(), sourceHub.name(), targetHub.id(), targetHub.name());
        } catch (Exception ex) {
            log.warn("Failed to create repositioning mission in-process: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private static MissionClientVm toMissionClientVm(FleetMissionSummary summary) {
        return new MissionClientVm(
                summary.id(),
                summary.code(),
                summary.name(),
                summary.status(),
                summary.departureHubId(),
                summary.arrivalHubId(),
                summary.droneId(),
                summary.payloadWeightKg(),
                summary.estimatedDistance(),
                summary.estimatedDuration(),
                summary.requiredCapabilities(),
                summary.scheduledAt(),
                summary.createdOn());
    }

    @Override
    public Optional<String> createRepositioningFlight(
            String missionId, String droneId, HubClientVm sourceHub, HubClientVm targetHub) {
        if (sourceHub == null || targetHub == null
                || sourceHub.latitude() == null || sourceHub.longitude() == null
                || targetHub.latitude() == null || targetHub.longitude() == null) {
            return Optional.empty();
        }
        FlightCommandPort flightCommandPort = flightCommandPortProvider != null
                ? flightCommandPortProvider.getIfAvailable()
                : null;
        if (flightCommandPort == null) {
            return Optional.empty();
        }
        try {
            ZonedDateTime depTime = ZonedDateTime.now().plusMinutes(2);
            ZonedDateTime arrTime = depTime.plusMinutes(25);
            List<List<Double>> coords = List.of(
                    List.of(sourceHub.longitude(), sourceHub.latitude()),
                    List.of(targetHub.longitude(), targetHub.latitude()));
            CreateFlightCommand command = new CreateFlightCommand(
                    null, droneId, sourceHub.id(), targetHub.id(), null,
                    depTime, arrTime, 60.0, null, null, coords, null,
                    missionId, null, null, null, 0.0, null, 0, "none",
                    "repositioning", "autonomous", null, null, null, null, null);
            return flightCommandPort.createFlight(command)
                    .map(FlightBriefSummary::id)
                    .filter(id -> !id.isBlank());
        } catch (Exception ex) {
            log.warn("Failed to create repositioning flight in-process: {}", ex.getMessage());
            return Optional.empty();
        }
    }
}
