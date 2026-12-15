package com.utm.registry.airspace.api.viewmodel.zone;

import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.AirspaceZoneStatus;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.ZonedDateTime;
import java.util.Map;

@Schema(description = "Detailed profile and spatial parameters of an Airspace Zone / Geofence")
public record AirspaceZoneVm(
        String id,
        String code,
        String hubId,
        String name,
        AirspaceZoneType zoneType,
        Double altitudeCeiling,
        Double altitudeFloor,
        ZonedDateTime effectiveStart,
        ZonedDateTime effectiveEnd,
        Integer priority,
        Map<String, Object> rules,
        Map<String, Object> schedule,
        GeoJsonPolygonVm geometry,
        AirspaceZoneStatus status,
        String description,
        ZonedDateTime createdOn,
        String createdBy,
        ZonedDateTime lastModifiedOn,
        String lastModifiedBy,
        AirspaceRestriction restriction,
        AirspaceReason reason,
        VerticalReferenceType verticalReference,
        AirspaceZoneAuthorityVm authority,
        String conditionExpression
) {
    public AirspaceZoneVm(
            String id,
            String code,
            String hubId,
            String name,
            AirspaceZoneType zoneType,
            Double altitudeCeiling,
            GeoJsonPolygonVm geometry,
            AirspaceZoneStatus status,
            String description,
            ZonedDateTime createdOn,
            String createdBy,
            ZonedDateTime lastModifiedOn,
            String lastModifiedBy
    ) {
        this(id, code, hubId, name, zoneType, altitudeCeiling, 0.0, null, null,
                0, null, null, geometry, status, description, createdOn, createdBy, lastModifiedOn, lastModifiedBy,
                zoneType != null ? zoneType.defaultRestriction() : null,
                zoneType != null ? zoneType.defaultReason() : null,
                VerticalReferenceType.AGL, null, null);
    }

    public AirspaceZoneVm(
            String id,
            String code,
            String hubId,
            String name,
            AirspaceZoneType zoneType,
            Double altitudeCeiling,
            Double altitudeFloor,
            ZonedDateTime effectiveStart,
            ZonedDateTime effectiveEnd,
            Integer priority,
            Map<String, Object> rules,
            Map<String, Object> schedule,
            GeoJsonPolygonVm geometry,
            AirspaceZoneStatus status,
            String description,
            ZonedDateTime createdOn,
            String createdBy,
            ZonedDateTime lastModifiedOn,
            String lastModifiedBy
    ) {
        this(id, code, hubId, name, zoneType, altitudeCeiling, altitudeFloor, effectiveStart, effectiveEnd,
                priority, rules, schedule, geometry, status, description, createdOn, createdBy, lastModifiedOn, lastModifiedBy,
                zoneType != null ? zoneType.defaultRestriction() : null,
                zoneType != null ? zoneType.defaultReason() : null,
                VerticalReferenceType.AGL, null, null);
    }
}
