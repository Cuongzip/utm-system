package com.utm.contracts.event;

import java.time.Instant;

public record DeviceLinkContractEvent(
        String eventType,
        String deviceId,
        String droneId,
        String protocol,
        String connectionStatus,
        Instant occurredAt
) {
    public static final String DEVICE_CONNECTED = "DEVICE_CONNECTED";
    public static final String DEVICE_DISCONNECTED = "DEVICE_DISCONNECTED";
    public static final String DEVICE_BOUND = "DEVICE_BOUND";
    public static final String DEVICE_UNBOUND = "DEVICE_UNBOUND";
}
