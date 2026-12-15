package com.utm.intelligence.foresight.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ForesightSimulatePostVm(
        List<ResolutionManeuverVm> maneuvers,
        Integer horizon,
        Integer step
) {
}
