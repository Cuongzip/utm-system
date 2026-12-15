package com.utm.flightops.fleet.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DroneClientVm(
        String id,
        String registrationNumber,
        String model,
        String manufacturer,
        String status,
        String homeHubId,
        String currentHubId,
        @JsonAlias("maxPayload") Double maxPayloadKg,
        Double maxRangeM,
        Double batteryHealthPct,
        Double totalFlightHours,
        List<String> capabilities,
        ZonedDateTime nextMaintenance
) {
}
