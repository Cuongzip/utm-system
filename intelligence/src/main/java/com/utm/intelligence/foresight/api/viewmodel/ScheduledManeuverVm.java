package com.utm.intelligence.foresight.api.viewmodel;

public record ScheduledManeuverVm(
        String objectId,
        String objectLabel,
        String kind,
        String status,
        Double targetAltitudeM,
        Double returnCruiseAltM,
        Double targetSpeedMps,
        Double returnCruiseSpeedMps,
        Integer activatesInSec
) {
}
