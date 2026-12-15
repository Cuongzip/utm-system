package com.utm.flightops.fleet.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HubLocationClientVm(
        @JsonAlias("lat") Double latitude,
        @JsonAlias("lng") Double longitude
) {
}
