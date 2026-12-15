package com.utm.telemetrygw.telemetry.domain.policy;

import com.utm.telemetrygw.telemetry.domain.model.RidOperationalStatus;

import java.util.Locale;

public class AstmTelemetryNormalizationPolicy {

    private static final double SENTINEL_EPSILON = 1e-6;
    private static final double ASTM_UNKNOWN_HEIGHT_M = -1000.0;
    private static final double ASTM_UNKNOWN_SPEED_MS = 255.0;
    private static final double ASTM_MAX_SPEED_MS = 254.25;
    private static final double ASTM_UNKNOWN_VERTICAL_SPEED_MS = 63.0;
    private static final double ASTM_MAX_ABS_VERTICAL_SPEED_MS = 62.0;
    private static final double ASTM_UNKNOWN_HEADING_DEG = 361.0;

    public Double normalizeHeight(Double value) {
        if (value != null && Math.abs(value - ASTM_UNKNOWN_HEIGHT_M) < SENTINEL_EPSILON) {
            return null;
        }
        return value;
    }

    public Double normalizeSpeed(Double speed) {
        if (speed == null) {
            return null;
        }
        if (Math.abs(speed - ASTM_UNKNOWN_SPEED_MS) < SENTINEL_EPSILON) {
            return null;
        }
        if (speed < 0.0 || speed > ASTM_MAX_SPEED_MS) {
            throw new InvalidTelemetryValueException("speed", speed);
        }
        return speed;
    }

    public Double normalizeVerticalSpeed(Double verticalSpeed) {
        if (verticalSpeed == null) {
            return null;
        }
        if (Math.abs(Math.abs(verticalSpeed) - ASTM_UNKNOWN_VERTICAL_SPEED_MS) < SENTINEL_EPSILON) {
            return null;
        }
        if (Math.abs(verticalSpeed) > ASTM_MAX_ABS_VERTICAL_SPEED_MS) {
            throw new InvalidTelemetryValueException("verticalSpeed", verticalSpeed);
        }
        return verticalSpeed;
    }

    public Double normalizeHeading(Double heading) {
        if (heading == null) {
            return null;
        }
        if (Math.abs(heading - ASTM_UNKNOWN_HEADING_DEG) < SENTINEL_EPSILON) {
            return null;
        }
        if (Math.abs(heading - 360.0) < SENTINEL_EPSILON) {
            return 0.0;
        }
        if (heading < 0.0 || heading > 360.0) {
            throw new InvalidTelemetryValueException("heading", heading);
        }
        return heading;
    }

    public void validateTimestampAccuracy(Double timestampAccuracyS) {
        if (timestampAccuracyS != null && timestampAccuracyS < 0.0) {
            throw new InvalidTelemetryValueException("timestampAccuracyS", timestampAccuracyS);
        }
    }

    public RidOperationalStatus resolveOperationalStatus(
            RidOperationalStatus explicit,
            String systemStatus,
            String flightMode,
            String flightId,
            Double altitudeAgl,
            Double speed) {
        String systemStatusUpper = systemStatus != null ? systemStatus.trim().toUpperCase(Locale.ROOT) : "";
        String flightModeUpper = flightMode != null ? flightMode.trim().toUpperCase(Locale.ROOT) : "";

        // ASTM F3411-22a emergency status overrides all other operational modes.
        if (explicit == RidOperationalStatus.EMERGENCY
                || "EMERGENCY".equals(systemStatusUpper)
                || "CRITICAL".equals(systemStatusUpper)
                || "EMERGENCY_STOP".equals(flightModeUpper)) {
            return RidOperationalStatus.EMERGENCY;
        }
        if (explicit != null) {
            return explicit;
        }
        if ("LANDED".equals(flightModeUpper)
                || "STANDBY".equals(flightModeUpper)
                || "IDLE".equals(flightModeUpper)
                || "AUTO_READY".equals(flightModeUpper)) {
            return RidOperationalStatus.GROUND;
        }
        if (altitudeAgl != null && altitudeAgl <= 0.5 && (speed == null || speed < 0.5)) {
            return RidOperationalStatus.GROUND;
        }
        if ((flightId != null && !flightId.isBlank())
                || (altitudeAgl != null && altitudeAgl > 0.5)
                || (speed != null && speed >= 0.5)) {
            return RidOperationalStatus.AIRBORNE;
        }
        return RidOperationalStatus.UNDECLARED;
    }
}
