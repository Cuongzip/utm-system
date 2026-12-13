package com.utm.contracts.event;

import java.time.Instant;

public record TelemetryIngestContractEvent(
        String flightId,
        String droneId,
        double latitude,
        double longitude,
        double altitudeMsl,
        Double altitudeAgl,
        Double groundSpeedMs,
        Double headingDeg,
        Double batteryPct,
        String sourceProtocol,
        Instant timestamp
) {
}
