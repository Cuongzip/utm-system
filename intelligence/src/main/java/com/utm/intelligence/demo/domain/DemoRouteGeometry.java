package com.utm.intelligence.demo.domain;

public final class DemoRouteGeometry {

    public static final double DEMO_CRUISE_ALT_M = 120.0;
    public static final double DEMO_CRUISE_SPEED_MPS = 15.0;

    private DemoRouteGeometry() {
    }

    public record GeoPoint(double lat, double lon) {
    }

    public static GeoPoint computeEquidistantCrossingPoint(
            double lat1, double lon1, double lat2, double lon2, double perpOffsetMeters) {
        double midLat = (lat1 + lat2) / 2.0;
        double midLon = (lon1 + lon2) / 2.0;
        double cosMid = Math.max(0.1, Math.cos(Math.toRadians(midLat)));
        double dxM = (lon2 - lon1) * 111320.0 * cosMid;
        double dyM = (lat2 - lat1) * 111320.0;
        double len = Math.hypot(dxM, dyM);
        if (len < 10.0) {
            return new GeoPoint(midLat, midLon);
        }
        double perpX = (dyM / len) * perpOffsetMeters;
        double perpY = (-dxM / len) * perpOffsetMeters;
        double crossLat = midLat + (perpY / 111320.0);
        double crossLon = midLon + (perpX / (111320.0 * cosMid));
        return new GeoPoint(
                Math.round(crossLat * 1e6) / 1e6,
                Math.round(crossLon * 1e6) / 1e6);
    }
}
