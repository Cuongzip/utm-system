package com.utm.flightops.mission.application;

import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.fleet.api.FleetMissionSpi;
import com.utm.flightops.fleet.api.FleetMissionSummary;
import com.utm.flightops.mission.api.viewmodel.mission.MissionListVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPostVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPutVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;
import com.utm.flightops.mission.domain.model.MissionScheduleType;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
public class MissionFleetSpiAdapter implements FleetMissionSpi {

    private final MissionService missionService;

    public MissionFleetSpiAdapter(MissionService missionService) {
        this.missionService = missionService;
    }

    @Override
    public List<FleetMissionSummary> getMissionsByStatus(String status) {
        MissionListVm list = missionService.getMissions(status, null, null, null, null, 200, 0);
        if (list == null || list.items() == null) {
            return List.of();
        }
        return list.items().stream().map(MissionFleetSpiAdapter::toSummary).toList();
    }

    @Override
    public Optional<FleetMissionSummary> getMissionById(String missionId) {
        if (missionId == null || missionId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(toSummary(missionService.getMissionById(missionId.trim())));
        } catch (NotFoundException ex) {
            return Optional.empty();
        }
    }

    @Override
    public void updateMissionDrone(String missionId, String droneId) {
        if (missionId == null || missionId.isBlank()) {
            return;
        }
        MissionPutVm putVm = new MissionPutVm(
                null, null, null, null, null, null, null,
                droneId, null);
        missionService.updateMission(missionId.trim(), putVm);
    }

    @Override
    public Optional<String> createRepositioningMission(
            String droneId,
            String sourceHubId,
            String sourceHubName,
            String targetHubId,
            String targetHubName) {
        if (sourceHubId == null || sourceHubId.isBlank() || targetHubId == null || targetHubId.isBlank()) {
            return Optional.empty();
        }
        MissionPostVm postVm = new MissionPostVm(
                null,
                "Reposition: " + droneId + " (" + sourceHubName + " -> " + targetHubName + ")",
                "Automated fleet rebalancing transfer from " + sourceHubName + " to " + targetHubName,
                0.0,
                sourceHubId,
                targetHubId,
                MissionScheduleType.MANUAL,
                null,
                droneId,
                null);
        MissionVm created = missionService.createMission(postVm);
        return created != null ? Optional.ofNullable(created.id()) : Optional.empty();
    }

    private static FleetMissionSummary toSummary(MissionVm vm) {
        if (vm == null) {
            return null;
        }
        return new FleetMissionSummary(
                vm.id(),
                vm.code(),
                vm.name(),
                vm.status() != null ? vm.status().getValue() : null,
                vm.departureHubId(),
                vm.arrivalHubId(),
                vm.droneId(),
                vm.payloadWeightKg(),
                vm.estimatedDistance() != null ? vm.estimatedDistance() : vm.estimatedDistanceMeters(),
                vm.estimatedDuration(),
                vm.requiredCapabilities(),
                vm.scheduledAt(),
                vm.createdOn());
    }
}
