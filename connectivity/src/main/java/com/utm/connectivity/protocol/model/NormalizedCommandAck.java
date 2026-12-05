package com.utm.connectivity.protocol.model;

public record NormalizedCommandAck(
        String commandId,
        String droneId,
        String deviceId,
        String protocol,
        String status,
        String message,
        Integer rawResultCode
) {
}
