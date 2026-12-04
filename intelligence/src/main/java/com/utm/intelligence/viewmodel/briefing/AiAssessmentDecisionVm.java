package com.utm.intelligence.viewmodel.briefing;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiAssessmentDecisionVm(
        String decision,
        String confidence,
        List<String> blockingReasons,
        List<String> conditions,
        String humanSummary
) {
}
