package com.utm.intelligence.foresight.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ForesightApplyPostVm(
        ResolutionManeuverVm maneuver,
        String conflictId,
        Integer horizon,
        Integer step
) {
}
