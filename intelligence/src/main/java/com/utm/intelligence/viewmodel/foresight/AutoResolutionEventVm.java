package com.utm.intelligence.viewmodel.foresight;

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
