package com.utm.contracts.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DeviceLinkContractEvent(
        String eventType,
        String deviceId,
        String droneId,
        String deviceIdentifier,
        String protocol,
        String connectionStatus,
        String registrationStatus,
        Instant lastSeenAt,
        Instant occurredAt
) {
    public static final String DEVICE_CONNECTED = "DEVICE_CONNECTED";
    public static final String DEVICE_DISCONNECTED = "DEVICE_DISCONNECTED";
    public static final String DEVICE_BOUND = "DEVICE_BOUND";
    public static final String DEVICE_UNBOUND = "DEVICE_UNBOUND";
    public static final String DEVICE_REVOKED = "DEVICE_REVOKED";

    public DeviceLinkContractEvent(
            String eventType,
            String deviceId,
            String droneId,
            String protocol,
            String connectionStatus,
            Instant occurredAt
    ) {
        this(eventType, deviceId, droneId, null, protocol, connectionStatus, "ACTIVE", occurredAt, occurredAt);
    }
}
