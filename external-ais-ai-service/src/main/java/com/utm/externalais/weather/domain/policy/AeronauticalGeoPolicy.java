package com.utm.externalais.weather.domain.policy;

public class AeronauticalGeoPolicy {

    private static final double ORIGIN_SHIFT = 20037508.342789244;
    private static final double FEET_TO_M = 0.3048;
    private static final double FL_TO_M = 30.48;
    private static final double KNOT_TO_MS = 0.514444;
    private static final double FPM_TO_MS = 0.00508;

    public double[] lonLatToWebMercator(double lon, double lat) {
        double x = lon * ORIGIN_SHIFT / 180.0;
        double clampedLat = Math.max(-85.05112878, Math.min(85.05112878, lat));
        double y = Math.log(Math.tan((90.0 + clampedLat) * Math.PI / 360.0)) / (Math.PI / 180.0);
        y = y * ORIGIN_SHIFT / 180.0;
        return new double[]{x, y};
    }

    public String mapOpenaipType(int code) {
        return switch (code) {
            case 1 -> "RESTRICTED";
            case 2 -> "DANGER";
            case 3 -> "PROHIBITED";
            case 4 -> "CTR";
            case 7 -> "TMA";
            case 21 -> "NO_FLY_ZONE";
            default -> "OTHER";
        };
    }

    public String mapOpenaipSeverity(String mappedType) {
        return switch (mappedType) {
            case "PROHIBITED", "NO_FLY_ZONE" -> "critical";
            case "RESTRICTED", "DANGER", "CTR" -> "warning";
            default -> "info";
        };
    }

    public double convertOpenaipLimitMeters(double value, int unit) {
        return switch (unit) {
            case 1 -> Math.round(value * FEET_TO_M * 10.0) / 10.0;
            case 6 -> Math.round(value * FL_TO_M * 10.0) / 10.0;
            default -> Math.round(value * 10.0) / 10.0;
        };
    }

    public Double feetToMeters(Double feet) {
        return feet != null ? Math.round(feet * FEET_TO_M * 10.0) / 10.0 : null;
    }

    public Double knotsToMs(Double knots) {
        return knots != null ? Math.round(knots * KNOT_TO_MS * 10.0) / 10.0 : null;
    }

    public Double fpmToMs(Double fpm) {
        return fpm != null ? Math.round(fpm * FPM_TO_MS * 100.0) / 100.0 : null;
    }
}
