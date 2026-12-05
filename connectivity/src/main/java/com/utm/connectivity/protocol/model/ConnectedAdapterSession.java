package com.utm.connectivity.protocol.model;

import java.time.ZonedDateTime;

public record ConnectedAdapterSession(
        String deviceId,
        String deviceIdentifier,
        String droneId,
        String protocol,
        String endpoint,
        ZonedDateTime connectedAt,
        ZonedDateTime lastSeenAt
) {
}
