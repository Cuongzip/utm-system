package com.utm.safety.conflict.infrastructure.client;

public interface ConflictDroneCommandClient {

    boolean dispatchCommand(String droneId, String flightId, String commandType, int priority, String parametersJson);
}
