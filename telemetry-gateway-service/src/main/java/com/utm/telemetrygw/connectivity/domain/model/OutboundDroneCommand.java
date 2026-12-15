package com.utm.telemetrygw.connectivity.domain.model;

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
