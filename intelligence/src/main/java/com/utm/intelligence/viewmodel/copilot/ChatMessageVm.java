package com.utm.intelligence.viewmodel.copilot;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatMessageVm(
        String role,
        Object content
) {
}
