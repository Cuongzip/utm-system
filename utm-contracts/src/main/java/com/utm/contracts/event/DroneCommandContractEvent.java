package com.utm.contracts.event;

import java.time.Instant;

public record DroneCommandContractEvent(
        String commandId,
        String droneId,
        String flightId,
        String commandType,
        Integer priority,
        String parameters,
        String status,
        Instant occurredAt
) {
}
