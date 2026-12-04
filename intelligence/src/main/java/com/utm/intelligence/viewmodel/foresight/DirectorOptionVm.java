package com.utm.intelligence.viewmodel.foresight;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DirectorOptionVm(
        String kind,
        String label,
        Integer delaySec,
        Double altitudeDeltaM,
        Double lateralOffsetM,
        String objectId,
        String rationale,
        String sideEffects
) {
}
