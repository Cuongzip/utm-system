package com.utm.contracts.client;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.util.List;
import java.util.Map;

@HttpExchange(accept = "application/json", contentType = "application/json")
public interface RegistryClient {

    @GetExchange("/api/v1/organizations/{id}")
    OrganizationSummary getOrganization(@PathVariable("id") String id);

    @GetExchange("/api/v1/hubs/{id}")
    HubSummary getHub(@PathVariable("id") String id);

    @GetExchange("/api/v1/drones/{id}")
    DroneSummary getDrone(@PathVariable("id") String id);

    @GetExchange("/api/v1/drones")
    PagedItems<DroneSummary> listDrones(
            @RequestParam(value = "organizationId", required = false) String organizationId,
            @RequestParam(value = "hubId", required = false) String hubId,
            @RequestParam(value = "status", required = false) String status);

    @PostExchange("/api/v1/airspace/check")
    AirspaceCheckSummary checkAirspace(@RequestBody Map<String, Object> request);

    @PostExchange("/api/v1/airspace/check-batch")
    AirspaceCheckBatchResponse checkAirspaceBatch(@RequestBody AirspaceCheckBatchRequest request);

    record OrganizationSummary(String id, String code, String name, String status) {
    }

    record HubSummary(
            String id,
            String code,
            String name,
            String organizationId,
            Double latitude,
            Double longitude,
            Double altitudeMsl,
            String status) {
    }

    record DroneSummary(
            String id,
            String serialNumber,
            String registrationNumber,
            String model,
            String organizationId,
            String homeHubId,
            String currentHubId,
            String status,
            Double batteryPct,
            Double maxPayloadKg) {
    }

    record AirspaceCheckSummary(boolean compliant, List<String> violations) {
    }

    record AirspaceCheckPointRequest(Double lat, Double lon, Double alt) {
    }

    record AirspaceCheckBatchRequest(List<AirspaceCheckPointRequest> points) {
    }

    record AirspaceCheckPointResponse(boolean safe, List<Object> violations) {
    }

    record AirspaceCheckBatchResponse(List<AirspaceCheckPointResponse> results) {
    }

    record PagedItems<T>(List<T> items, long total) {
    }
}
