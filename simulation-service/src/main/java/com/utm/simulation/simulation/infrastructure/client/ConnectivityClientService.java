package com.utm.simulation.simulation.infrastructure.client;

import com.utm.simulation.simulation.api.viewmodel.client.ConnectivityDeviceBriefVm;

import java.util.List;
import java.util.Optional;

public interface ConnectivityClientService {

    boolean sendHeartbeat(String deviceId);

    default boolean disconnectDevice(String deviceId) {
        return true;
    }

    default boolean hasActiveExternalConnection(String droneId) {
        return false;
    }

    default boolean supportsBulkOnlineDevices() {
        return false;
    }

    default Optional<List<ConnectivityDeviceBriefVm>> getOnlineDevices() {
        return Optional.empty();
    }
}
