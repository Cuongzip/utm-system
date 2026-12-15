package com.utm.safety.conflict.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AirspaceCheckPostVm(
        Double lat,
        Double lon,
        Double alt
) {
}
