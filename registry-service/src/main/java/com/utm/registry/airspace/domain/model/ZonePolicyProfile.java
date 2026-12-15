package com.utm.registry.airspace.domain.model;

import java.time.ZonedDateTime;

public record ZonePolicyProfile(
        String id,
        String name,
        AirspaceZoneType zoneType,
        Double effectiveFloor,
        Double effectiveCeiling,
        AirspaceRestriction effectiveRestriction,
        AirspaceReason effectiveReason,
        VerticalReferenceType verticalReference,
        ZonedDateTime effectiveStart,
        ZonedDateTime effectiveEnd,
        ParsedSchedule parsedSchedule) {
}
