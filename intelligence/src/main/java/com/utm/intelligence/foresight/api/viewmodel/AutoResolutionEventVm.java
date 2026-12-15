package com.utm.intelligence.foresight.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AutoResolutionEventVm(
        String id,
        String conflictId,
        String executedAt,
        String reason,
        String kind,
        String label,
        String targetFlightLabel
) {
}
