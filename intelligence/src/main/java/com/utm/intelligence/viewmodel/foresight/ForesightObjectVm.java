package com.utm.intelligence.viewmodel.foresight;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ForesightObjectVm(
        String id,
        String kind,
        String label,
        double lat,
        double lon,
        double altitudeM,
        double headingDeg,
        double speedMps,
        double verticalSpeedMps
) {
}
