package com.utm.flight.infrastructure.client;

import com.utm.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flight.api.viewmodel.feasibility.DroneEnergySpecVm;

import java.util.Optional;

public interface DroneClientService {
    boolean checkDroneExists(String droneId);
    Optional<DroneBriefVm> getDroneById(String droneId);
    Optional<DroneEnergySpecVm> getDroneEnergySpec(String droneId);

    default void sendDroneCommand(String droneId, String commandType, String flightId, String payloadJson) {
    }

    default boolean dispatchDroneCommand(String droneId, String commandType, String flightId, String payloadJson) {
        sendDroneCommand(droneId, commandType, flightId, payloadJson);
        return true;
    }
}
