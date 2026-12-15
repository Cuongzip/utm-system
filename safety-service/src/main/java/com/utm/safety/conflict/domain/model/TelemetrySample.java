package com.utm.safety.conflict.domain.model;

import java.time.Instant;

public record TelemetrySample(
        String flightId,
        String droneId,
        Double latitude,
        Double longitude,
        Double effectiveAltitudeM,
        Double speedMps,
        Double headingDeg,
        Double verticalSpeedMps,
        String flightMode,
        Double horizontalAccuracyM,
        Double verticalAccuracyM,
        boolean emergencyManeuverOrStatus,
        Instant timestamp
) {
}
