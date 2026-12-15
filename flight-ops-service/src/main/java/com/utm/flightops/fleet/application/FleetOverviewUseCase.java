package com.utm.flightops.fleet.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.HubClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.MissionClientVm;
import com.utm.flightops.fleet.api.viewmodel.overview.DroneAvailabilityVm;
import com.utm.flightops.fleet.api.viewmodel.overview.FleetOverviewVm;
import com.utm.flightops.fleet.api.viewmodel.overview.HubFleetStatusVm;
import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.infrastructure.client.FleetInteropClientService;
import com.utm.flightops.fleet.infrastructure.concurrency.FleetAsyncExecutor;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@Service
public class FleetOverviewUseCase {

    private final FleetInteropClientService interopClient;
    private final FleetAsyncExecutor asyncExecutor;
    private final UnifiedDroneScoringEngine scoringEngine;

    public FleetOverviewUseCase(
            FleetInteropClientService interopClient,
            FleetAsyncExecutor asyncExecutor,
            UnifiedDroneScoringEngine scoringEngine) {
        this.interopClient = interopClient;
        this.asyncExecutor = asyncExecutor;
        this.scoringEngine = scoringEngine;
    }

    public FleetOverviewVm getFleetOverview() {
        CompletableFuture<List<DroneClientVm>> dronesFuture = asyncExecutor.supplyAsync(() -> interopClient.getAllDrones(null));
        CompletableFuture<List<HubClientVm>> hubsFuture = asyncExecutor.supplyAsync(interopClient::getAllHubs);
        CompletableFuture<List<MissionClientVm>> activeMissionsFuture = asyncExecutor.supplyAsync(() -> interopClient.getMissionsByStatus("executing"));
        CompletableFuture<List<MissionClientVm>> scheduledMissionsFuture = asyncExecutor.supplyAsync(() -> interopClient.getMissionsByStatus("scheduled"));
        List<DroneClientVm> drones = asyncExecutor.joinUnchecked(dronesFuture);
        List<HubClientVm> hubs = asyncExecutor.joinUnchecked(hubsFuture);
        List<MissionClientVm> activeMissions = asyncExecutor.joinUnchecked(activeMissionsFuture);
        List<MissionClientVm> scheduledMissions = asyncExecutor.joinUnchecked(scheduledMissionsFuture);

        List<DroneCandidateProfile> profiles = drones.stream().map(ScoringEngineService::toDroneProfile).toList();
        int[] counts = scoringEngine.countDroneStatuses(profiles);
        Map<String, List<DroneClientVm>> byHub = groupDronesByHub(drones);
        List<HubFleetStatusVm> hubStatuses = hubs.stream()
                .filter(FleetOverviewUseCase::isActiveHub)
                .map(h -> buildHubFleetStatus(h, byHub.getOrDefault(h.id(), List.of())))
                .toList();

        double avgHours = scoringEngine.calculateAverageFlightHours(profiles);
        int health = scoringEngine.calculateFleetHealth(profiles, ZonedDateTime.now());

        return new FleetOverviewVm(
                drones.size(), counts[0], counts[1], counts[2], counts[3], counts[4],
                activeMissions.size(), scheduledMissions.size(), hubStatuses, health, avgHours);
    }

    public HubFleetStatusVm getHubStatus(String hubId) {
        HubClientVm hub = interopClient.getHubById(hubId)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId));
        return buildHubFleetStatus(hub, interopClient.getAllDrones(hubId));
    }

    public List<DroneClientVm> getDronesAtHub(String hubId) {
        interopClient.getHubById(hubId)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId));
        return interopClient.getAllDrones(hubId);
    }

    public List<DroneAvailabilityVm> getAvailableDrones(String hubId) {
        CompletableFuture<List<DroneClientVm>> dronesFuture = asyncExecutor.supplyAsync(() -> interopClient.getAllDrones(hubId));
        CompletableFuture<List<MissionClientVm>> executingFuture = asyncExecutor.supplyAsync(() -> interopClient.getMissionsByStatus("executing"));
        CompletableFuture<List<MissionClientVm>> scheduledFuture = asyncExecutor.supplyAsync(() -> interopClient.getMissionsByStatus("scheduled"));
        return buildDroneAvailabilities(
                asyncExecutor.joinUnchecked(dronesFuture),
                asyncExecutor.joinUnchecked(executingFuture),
                asyncExecutor.joinUnchecked(scheduledFuture));
    }

    public List<DroneAvailabilityVm> buildDroneAvailabilities(
            List<DroneClientVm> drones, List<MissionClientVm> executing, List<MissionClientVm> scheduled) {
        Map<String, MissionClientVm> droneMissionMap = new HashMap<>();
        for (MissionClientVm m : executing) {
            if (m.droneId() != null) droneMissionMap.putIfAbsent(m.droneId(), m);
        }
        for (MissionClientVm m : scheduled) {
            if (m.droneId() != null) droneMissionMap.putIfAbsent(m.droneId(), m);
        }
        return drones.stream()
                .map(d -> {
                    MissionClientVm assigned = droneMissionMap.get(d.id());
                    return new DroneAvailabilityVm(
                            d, d.status(),
                            d.currentHubId() != null ? d.currentHubId() : d.homeHubId(),
                            assigned != null ? assigned.id() : null,
                            estimateAvailableAt(assigned));
                })
                .toList();
    }

    public HubFleetStatusVm buildHubFleetStatus(HubClientVm hub, List<DroneClientVm> drones) {
        List<DroneCandidateProfile> profiles = drones.stream().map(ScoringEngineService::toDroneProfile).toList();
        int[] counts = scoringEngine.countDroneStatuses(profiles);
        int cap = hub.maxDroneCapacity() != null && hub.maxDroneCapacity() > 0 ? hub.maxDroneCapacity() : 0;
        double util = cap > 0 ? Math.round(((double) drones.size() / cap) * 10000.0) / 100.0 : 0.0;
        List<String> ids = drones.stream().map(DroneClientVm::id).toList();
        return new HubFleetStatusVm(
                hub.id(), hub.name(), drones.size(),
                counts[0], counts[1], counts[2], counts[3], ids, util, ZonedDateTime.now());
    }

    public Map<String, List<DroneClientVm>> groupDronesByHub(List<DroneClientVm> drones) {
        Map<String, List<DroneClientVm>> grouped = new HashMap<>();
        for (DroneClientVm d : drones) {
            String hubId = d.currentHubId() != null && !d.currentHubId().isBlank() ? d.currentHubId() : d.homeHubId();
            if (hubId != null && !hubId.isBlank()) {
                grouped.computeIfAbsent(hubId, k -> new ArrayList<>()).add(d);
            }
        }
        return grouped;
    }

    public static boolean isActiveHub(HubClientVm hub) {
        return hub != null && (hub.status() == null || !"inactive".equalsIgnoreCase(hub.status().trim()));
    }

    private ZonedDateTime estimateAvailableAt(MissionClientVm mission) {
        if (mission == null) return null;
        int dur = mission.estimatedDuration() != null && mission.estimatedDuration() > 0
                ? mission.estimatedDuration() : 1800;
        if ("scheduled".equalsIgnoreCase(mission.status()) && mission.scheduledAt() != null) {
            return mission.scheduledAt().plusSeconds(dur);
        }
        if ("executing".equalsIgnoreCase(mission.status())) {
            ZonedDateTime base = mission.createdOn() != null ? mission.createdOn() : ZonedDateTime.now();
            return base.plusSeconds(dur);
        }
        return null;
    }
}
