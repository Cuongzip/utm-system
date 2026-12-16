package com.utm.safety.foresight.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.ZonedDateTime;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AirspaceZoneClientVm(
        String id,
        String code,
        String name,
        String zoneType,
        Double altitudeFloor,
        Double altitudeCeiling,
        String status,
        GeoJsonPolygonClientVm geometry,
        String restriction,
        String reason,
        String verticalReference,
        ZonedDateTime effectiveStart,
        ZonedDateTime effectiveEnd,
        Map<String, Object> rules,
        Map<String, Object> schedule,
        String conditionExpression
) {
    public AirspaceZoneClientVm(
            String id,
            String code,
            String name,
            String zoneType,
            Double altitudeFloor,
            Double altitudeCeiling,
            String status,
            GeoJsonPolygonClientVm geometry) {
        this(id, code, name, zoneType, altitudeFloor, altitudeCeiling, status, geometry,
                null, null, null, null, null, null, null, null);
    }
}
