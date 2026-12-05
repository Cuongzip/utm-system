package com.utm.intelligence.viewmodel.foresight;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmOptionText(
        int index,
        String label,
        String rationale,
        String sideEffects
) {
}
