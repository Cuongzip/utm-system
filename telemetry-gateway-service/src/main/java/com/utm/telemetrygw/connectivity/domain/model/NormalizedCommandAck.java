package com.utm.telemetrygw.connectivity.domain.model;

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
