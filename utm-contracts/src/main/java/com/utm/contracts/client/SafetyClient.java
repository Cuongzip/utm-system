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
public interface SafetyClient {

    @GetExchange("/api/v1/conflicts")
    PagedSafetyItems<ConflictSummary> listConflicts(
            @RequestParam(value = "status", required = false) String status);

    @PostExchange("/api/v1/conflicts/trajectory-check")
    Map<String, Object> checkStrategicTrajectory(@RequestBody Map<String, Object> request);

    @GetExchange("/api/v1/alerts")
    PagedSafetyItems<AlertSummary> listAlerts(
            @RequestParam(value = "status", required = false) String status);

    @PostExchange("/api/v1/alerts")
    AlertSummary triggerAlert(@RequestBody Map<String, Object> alertRequest);

    @GetExchange("/api/v1/emergencies/{id}")
    EmergencySummary getEmergency(@PathVariable("id") String id);

    @PostExchange("/api/v1/emergencies")
    EmergencySummary reportEmergency(@RequestBody Map<String, Object> emergencyRequest);

    record ConflictSummary(
            String id,
            String primaryFlightId,
            String secondaryFlightId,
            String conflictType,
            String severity,
            String status,
            Instant detectedAt) {
    }

    record AlertSummary(
            String id,
            String flightId,
            String droneId,
            String alertType,
            String severity,
            String status,
            String message,
            Instant createdAt) {
    }

    record EmergencySummary(
            String id,
            String incidentNumber,
            String flightId,
            String droneId,
            String emergencyType,
            String severity,
            String status) {
    }

    record PagedSafetyItems<T>(List<T> items, long total) {
    }
}
