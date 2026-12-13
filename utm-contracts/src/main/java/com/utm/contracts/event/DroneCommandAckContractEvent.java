package com.utm.contracts.event;

import java.time.Instant;

public record DroneCommandAckContractEvent(
        String commandId,
        String droneId,
        String flightId,
        String commandType,
        String status,
        Integer retryCount,
        String message,
        Instant occurredAt
) {
}
