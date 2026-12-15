package com.utm.flightops.fleet.api;

import java.util.List;
import java.util.Optional;

public interface FleetMissionSpi {

    List<FleetMissionSummary> getMissionsByStatus(String status);

    Optional<FleetMissionSummary> getMissionById(String missionId);

    void updateMissionDrone(String missionId, String droneId);

    Optional<String> createRepositioningMission(
            String droneId,
            String sourceHubId,
            String sourceHubName,
            String targetHubId,
            String targetHubName);
}
