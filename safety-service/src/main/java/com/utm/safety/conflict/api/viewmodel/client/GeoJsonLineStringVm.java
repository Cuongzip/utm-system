package com.utm.safety.conflict.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record GeoJsonLineStringVm(
        String type,
        List<List<Double>> coordinates
) {
    public static GeoJsonLineStringVm empty() {
        return new GeoJsonLineStringVm("LineString", List.of());
    }

    public static GeoJsonLineStringVm of(List<List<Double>> coordinates) {
        return new GeoJsonLineStringVm("LineString", coordinates != null ? coordinates : List.of());
    }
}
