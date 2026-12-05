package com.utm.connectivity.protocol.model;

public record OutboundDroneCommand(
        String commandId,
        String droneId,
        String flightId,
        String commandType,
        String parametersJson,
        int priority,
        int timeoutMs
) {
}
