package com.utm.safety.foresight.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdsbAircraftClientVm(
        String hex,
        String callsign,
        @JsonAlias("latitude") Double lat,
        @JsonAlias("longitude") Double lon,
        Double altitudeFt,
        Double groundSpeedKt,
        @JsonAlias("headingDeg") Double trackDeg,
        Double verticalRateFpm,
        Boolean onGround
) {
}
