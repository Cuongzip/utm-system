package com.utm.flightops.fleet.infrastructure.client;

import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.HubClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.MissionClientVm;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface FleetInteropClientService {

    List<HubClientVm> getAllHubs();

    Optional<HubClientVm> getHubById(String hubId);

    List<DroneClientVm> getAllDrones(String hubId);

    Optional<DroneClientVm> getDroneById(String droneId);

    List<MissionClientVm> getMissionsByStatus(String status);

    Optional<MissionClientVm> getMissionById(String missionId);

    Optional<Double> getLatestBatteryLevel(String droneId);

    default Map<String, Double> getActiveBatteryLevelsByDrone() {
        return Collections.emptyMap();
    }

    void updateDroneStatus(String droneId, String status);

    void updateDroneHub(String droneId, String hubId);

    void updateMissionDrone(String missionId, String droneId);

    Optional<String> createRepositioningMission(String droneId, HubClientVm sourceHub, HubClientVm targetHub);

    Optional<String> createRepositioningFlight(String missionId, String droneId, HubClientVm sourceHub, HubClientVm targetHub);
}
