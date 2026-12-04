package com.utm.intelligence.viewmodel.foresight;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ResolutionManeuverVm(
        String objectId,
        String kind,
        Integer delaySec,
        Double altitudeDeltaM,
        Double lateralOffsetM
) {
}
