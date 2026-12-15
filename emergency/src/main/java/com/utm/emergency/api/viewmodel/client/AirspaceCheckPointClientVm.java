package com.utm.emergency.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AirspaceCheckPointClientVm(
        Double lat,
        Double lon,
        Double alt
) {
}
