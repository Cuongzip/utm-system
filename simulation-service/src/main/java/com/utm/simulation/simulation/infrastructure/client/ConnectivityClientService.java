package com.utm.simulation.simulation.infrastructure.client;

public interface ConnectivityClientService {

    boolean sendHeartbeat(String deviceId);

    default boolean disconnectDevice(String deviceId) {
        return true;
    }

    default boolean hasActiveExternalConnection(String droneId) {
        return false;
    }
}
