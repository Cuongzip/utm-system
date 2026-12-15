package com.utm.intelligence.foresight.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ForesightAdvisePostVm(
        PredictedConflictVm conflict
) {
}
