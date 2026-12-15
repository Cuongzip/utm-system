package com.utm.intelligence.ai.api.viewmodel.briefing;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiAssessmentDecisionVm(
        String decision,
        String confidence,
        List<String> blockingReasons,
        List<String> conditions,
        String humanSummary,
        List<LocalizedMessageVm> blockingReasonMessages,
        List<LocalizedMessageVm> conditionMessages,
        LocalizedMessageVm humanSummaryMessage
) {
    public AiAssessmentDecisionVm {
        blockingReasonMessages = blockingReasonMessages != null ? List.copyOf(blockingReasonMessages) : List.of();
        conditionMessages = conditionMessages != null ? List.copyOf(conditionMessages) : List.of();
    }

    public AiAssessmentDecisionVm(
            String decision,
            String confidence,
            List<String> blockingReasons,
            List<String> conditions,
            String humanSummary
    ) {
        this(decision, confidence, blockingReasons, conditions, humanSummary, List.of(), List.of(), null);
    }
}
