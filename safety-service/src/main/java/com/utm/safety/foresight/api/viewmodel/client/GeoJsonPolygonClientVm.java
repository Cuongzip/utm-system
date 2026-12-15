package com.utm.safety.foresight.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record GeoJsonPolygonClientVm(
        String type,
        List<List<List<Double>>> coordinates
) {
}
