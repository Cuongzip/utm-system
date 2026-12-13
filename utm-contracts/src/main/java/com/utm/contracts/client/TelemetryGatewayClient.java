package com.utm.contracts.client;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@HttpExchange(accept = "application/json", contentType = "application/json")
public interface TelemetryGatewayClient {

    @GetExchange("/api/v1/telemetry/latest")
    List<TelemetrySnapshot> getLatestTelemetry(
            @RequestParam(value = "flightId", required = false) String flightId);

    @GetExchange("/api/v1/telemetry/flights/{flightId}")
    List<TelemetrySnapshot> getFlightTelemetry(
            @PathVariable("flightId") String flightId,
            @RequestParam(value = "limit", required = false) Integer limit);

    @GetExchange("/api/v1/connectivity/devices/drone/{droneId}")
    DeviceConnectionSummary getDeviceByDrone(@PathVariable("droneId") String droneId);

    @PostExchange("/api/v1/connectivity/commands")
    CommandDispatchResult dispatchCommand(@RequestBody Map<String, Object> commandRequest);

    record TelemetrySnapshot(
            String flightId,
            String droneId,
            double latitude,
            double longitude,
            double altitudeMsl,
            Double altitudeAgl,
            Double groundSpeedMs,
            Double headingDeg,
            Double batteryPct,
            Instant timestamp) {
    }

    record DeviceConnectionSummary(
            String deviceId,
            String droneId,
            String protocol,
            String connectionStatus,
            Instant lastHeartbeatAt) {
    }

    record CommandDispatchResult(String commandId, String status, String message) {
    }
}
