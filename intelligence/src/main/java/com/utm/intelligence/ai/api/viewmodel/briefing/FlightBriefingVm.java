package com.utm.intelligence.ai.api.viewmodel.briefing;

public record FlightBriefingVm(
        String flightId,
        String flightNumber,
        String verdict,
        BriefingRouteVm route,
        BriefingSectionsVm sections,
        String generatedAt
) {
}
