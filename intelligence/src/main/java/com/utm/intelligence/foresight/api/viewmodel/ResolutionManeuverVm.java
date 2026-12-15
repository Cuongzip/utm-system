package com.utm.intelligence.foresight.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ResolutionManeuverVm(
        String objectId,
        String kind,
        Integer delaySec,
        Double altitudeDeltaM,
        Double lateralOffsetM,
        Double targetSpeedMps
) {
    public ResolutionManeuverVm(
            String objectId,
            String kind,
            Integer delaySec,
            Double altitudeDeltaM,
            Double lateralOffsetM
    ) {
        this(objectId, kind, delaySec, altitudeDeltaM, lateralOffsetM, null);
    }
}
