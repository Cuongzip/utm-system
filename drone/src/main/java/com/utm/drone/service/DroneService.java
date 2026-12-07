package com.utm.drone.service;

import com.utm.drone.model.enumeration.DroneStatus;
import com.utm.drone.viewmodel.drone.DroneListVm;
import com.utm.drone.viewmodel.drone.DronePostVm;
import com.utm.drone.viewmodel.drone.DronePutVm;
import com.utm.drone.viewmodel.drone.DroneVm;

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
