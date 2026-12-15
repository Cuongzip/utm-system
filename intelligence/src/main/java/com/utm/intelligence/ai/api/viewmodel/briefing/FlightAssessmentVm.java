package com.utm.intelligence.ai.api.viewmodel.briefing;

public record FlightAssessmentVm(
        String flightId,
        String flightNumber,
        boolean enabled,
        String deterministicVerdict,
        String model,
        AiAssessmentDecisionVm ai,
        FlightBriefingVm briefing,
        String generatedAt
) {
}
