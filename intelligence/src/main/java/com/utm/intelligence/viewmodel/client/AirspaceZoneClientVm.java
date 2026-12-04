package com.utm.intelligence.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AirspaceZoneClientVm(
        String id,
        String code,
        String name,
        String zoneType,
        Double altitudeFloor,
        Double altitudeCeiling,
        String status,
        GeoJsonPolygonClientVm geometry
) {
}
