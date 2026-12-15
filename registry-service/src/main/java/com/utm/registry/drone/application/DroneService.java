package com.utm.registry.drone.application;

import com.utm.registry.drone.api.viewmodel.drone.DroneListVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePostVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePutVm;
import com.utm.registry.drone.api.viewmodel.drone.DroneVm;
import com.utm.registry.drone.domain.model.DroneStatus;

public interface DroneService {

    DroneListVm getDrones(DroneStatus status, String homeHubId, String currentHubId, String ownerId, String search,
            int limit, int offset);

    default DroneListVm getDrones(DroneStatus status, String homeHubId, String ownerId, String search, int limit,
            int offset) {
        return getDrones(status, homeHubId, null, ownerId, search, limit, offset);
    }

    DroneVm getDroneById(String id);

    default DroneVm getDroneById(String id, boolean enrich) {
        return getDroneById(id);
    }

    DroneVm createDrone(DronePostVm dronePostVm);

    DroneVm updateDrone(String id, DronePutVm dronePutVm);

    default DroneVm updateDroneStatus(String id, DroneStatus status) {
        return updateDrone(id, new DronePutVm(null, null, null, status));
    }

    default DroneVm updateDroneHub(String id, String homeHubId, String currentHubId) {
        return updateDrone(id, new DronePutVm(
                homeHubId, null, null, null, currentHubId,
                null, null, null, null, null, null, null, null));
    }

    void deleteDrone(String id);
}
