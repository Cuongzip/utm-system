package com.utm.intelligence.foresight.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PredictedConflictVm(
        String id,
        int timeToConflictSec,
        int minSeparationM,
        LatLonVm location,
        int altitudeM,
        ObjectRefVm primary,
        ObjectRefVm secondary,
        Integer autoResolveInSec
) {
    public PredictedConflictVm(
            String id,
            int timeToConflictSec,
            int minSeparationM,
            LatLonVm location,
            int altitudeM,
            ObjectRefVm primary,
            ObjectRefVm secondary
    ) {
        this(id, timeToConflictSec, minSeparationM, location, altitudeM, primary, secondary, null);
    }
}
