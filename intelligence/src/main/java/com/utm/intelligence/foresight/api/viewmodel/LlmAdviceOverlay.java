package com.utm.intelligence.foresight.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmAdviceOverlay(
        String summary,
        String cause,
        int recommendedIndex,
        List<LlmOptionText> options
) {
}
