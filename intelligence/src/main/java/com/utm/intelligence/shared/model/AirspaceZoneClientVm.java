package com.utm.intelligence.shared.model;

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
