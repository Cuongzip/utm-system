package com.utm.conflict.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AirspaceCheckPostVm(
        Double lat,
        Double lon,
        Double alt
) {
}

