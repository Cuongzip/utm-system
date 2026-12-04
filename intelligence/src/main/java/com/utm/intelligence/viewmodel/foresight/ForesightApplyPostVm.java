package com.utm.intelligence.viewmodel.foresight;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ForesightApplyPostVm(
        ResolutionManeuverVm maneuver,
        String conflictId,
        Integer horizon,
        Integer step
) {
}
