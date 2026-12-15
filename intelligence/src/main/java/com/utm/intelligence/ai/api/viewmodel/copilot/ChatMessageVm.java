package com.utm.intelligence.ai.api.viewmodel.copilot;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatMessageVm(
        String role,
        Object content
) {
}
