package com.utm.contracts.client;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

import java.time.Instant;
import java.util.List;

@HttpExchange(accept = "application/json", contentType = "application/json")
public interface FlightOpsClient {

    @GetExchange("/api/v1/flights/{id}")
    FlightSummary getFlight(@PathVariable("id") String id);

    @GetExchange("/api/v1/flights")
    PagedFlights listFlights(
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "limit", required = false) Integer limit);

    @GetExchange("/api/v1/missions/{id}")
    MissionSummary getMission(@PathVariable("id") String id);

    @GetExchange("/api/v1/fleet/assignments")
    List<FleetAssignmentSummary> listFleetAssignments(
            @RequestParam(value = "status", required = false) String status);

    record FlightSummary(
            String id,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            String status,
            Double cruisingAltitudeM,
            Instant scheduledDeparture,
            Instant scheduledArrival) {
    }

    record PagedFlights(List<FlightSummary> items, long total) {
    }

    record MissionSummary(String id, String code, String name, String status, String hubId) {
    }

    record FleetAssignmentSummary(
            String id,
            String missionId,
            String droneId,
            String status,
            Double score) {
    }
}
