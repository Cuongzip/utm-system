package com.utm.registry.airspace.domain.model;

public record EvaluatedViolation(
        String severity,
        String reason,
        Double floor,
        Double ceiling,
        AirspaceRestriction restriction,
        AirspaceReason zoneReason,
        VerticalReferenceType verticalReference) {
}
