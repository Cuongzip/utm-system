package com.utm.safety.emergency.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdsbAircraftBriefVm(
        String hex,
        String callsign,
        @JsonAlias("lat") Double latitude,
        @JsonAlias("lon") Double longitude,
        Double altitudeM,
        Double altitudeFt,
        Boolean onGround
) {
    public Double effectiveAltitudeM() {
        if (altitudeM != null) {
            return altitudeM;
        }
        return altitudeFt != null ? altitudeFt * 0.3048 : null;
    }
}
