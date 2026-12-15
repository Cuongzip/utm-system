package com.utm.flightops.fleet.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record TelemetryClientVm(
        String droneId,
        @JsonAlias("batteryPercentage") Double batteryLevel
) {
}
