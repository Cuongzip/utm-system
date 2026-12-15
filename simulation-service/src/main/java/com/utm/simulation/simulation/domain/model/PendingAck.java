package com.utm.simulation.simulation.domain.model;

public record PendingAck(
        String commandId,
        String droneId,
        String flightId,
        String commandType,
        String status,
        String message
) {
}
