package com.utm.intelligence.foresight.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DirectorOptionVm(
        String kind,
        String label,
        Integer delaySec,
        Double altitudeDeltaM,
        Double lateralOffsetM,
        String objectId,
        String rationale,
        String sideEffects,
        Double targetSpeedMps,
        LocalizedMessageVm labelMessage,
        LocalizedMessageVm rationaleMessage,
        LocalizedMessageVm sideEffectsMessage
) {
    public DirectorOptionVm(
            String kind,
            String label,
            Integer delaySec,
            Double altitudeDeltaM,
            Double lateralOffsetM,
            String objectId,
            String rationale,
            String sideEffects
    ) {
        this(kind, label, delaySec, altitudeDeltaM, lateralOffsetM, objectId, rationale, sideEffects,
                null, null, null, null);
    }

    public DirectorOptionVm(
            String kind,
            String label,
            Integer delaySec,
            Double altitudeDeltaM,
            Double lateralOffsetM,
            String objectId,
            String rationale,
            String sideEffects,
            Double targetSpeedMps
    ) {
        this(kind, label, delaySec, altitudeDeltaM, lateralOffsetM, objectId, rationale, sideEffects,
                targetSpeedMps, null, null, null);
    }
}
