package com.utm.simulation.simulation.infrastructure.client;

import com.utm.simulation.simulation.api.viewmodel.client.MissionSimulationVm;
import com.utm.simulation.simulation.api.viewmodel.client.WaypointVm;

import java.util.List;
import java.util.Optional;

public interface MissionClientService {

    Optional<MissionSimulationVm> getMissionById(String missionId);

    default List<WaypointVm> toSimulationWaypoints(MissionSimulationVm mission) {
        if (mission == null || mission.waypoints() == null) {
            return List.of();
        }
        return mission.waypoints().stream()
                .filter(w -> w.latitude() != null && w.longitude() != null)
                .map(w -> new WaypointVm(
                        w.latitude(),
                        w.longitude(),
                        w.altitude() != null ? w.altitude() : 50.0,
                        w.speedToWaypoint(),
                        w.hoverDurationSec() != null ? w.hoverDurationSec() : 0,
                        w.headingAtWaypoint()))
                .toList();
    }
}
