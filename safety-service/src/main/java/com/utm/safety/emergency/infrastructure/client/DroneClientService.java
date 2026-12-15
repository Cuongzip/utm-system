package com.utm.safety.emergency.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.api.viewmodel.client.DroneBriefVm;

import java.util.Map;
import java.util.Optional;

public interface DroneClientService {
    boolean sendEmergencyCommand(String droneId, String command, String flightId, String incidentId);

    default boolean sendEmergencyCommand(String droneId, String command, String flightId, String incidentId,
            Map<String, Object> extraParams) {
        return sendEmergencyCommand(droneId, command, flightId, incidentId);
    }

    default Optional<DroneBriefVm> getDroneById(String droneId) {
        return Optional.empty();
    }

    default DegradedData<Optional<DroneBriefVm>> fetchDroneById(String droneId) {
        return DegradedData.live(getDroneById(droneId));
    }
}