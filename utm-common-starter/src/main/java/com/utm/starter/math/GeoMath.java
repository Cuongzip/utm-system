package com.utm.starter.math;

import java.util.List;

public final class GeoMath {

    public static final double EARTH_RADIUS_M = 6_371_000.0;

    public record GeoPoint(double lat, double lon) {
    }

    public record GeoPoint3D(double lat, double lon, double altitudeM) {
    }

    public record EnuVector(double eastM, double northM, double upM) {
        public double horizontalNorm() {
            return Math.hypot(eastM, northM);
        }

        public double norm3D() {
            return Math.sqrt(eastM * eastM + northM * northM + upM * upM);
        }
    }

    private GeoMath() {
    }

    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(normalizeLongitudeDelta(lon2 - lon1));
        double sinLat = Math.sin(dLat / 2.0);
        double sinLon = Math.sin(dLon / 2.0);
        double a = sinLat * sinLat
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * sinLon * sinLon;
        double clamped = Math.min(1.0, Math.max(0.0, a));
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(clamped), Math.sqrt(1.0 - clamped));
    }

    public static double distance3DMeters(
            double lat1, double lon1, double alt1M,
            double lat2, double lon2, double alt2M) {
        double horizontalM = haversineMeters(lat1, lon1, lat2, lon2);
        double verticalM = alt2M - alt1M;
        return Math.hypot(horizontalM, verticalM);
    }

    public static double initialBearingDegrees(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(normalizeLongitudeDelta(lon2 - lon1));
        double y = Math.sin(dLon) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    public static GeoPoint destinationPoint(double lat, double lon, double bearingDeg, double distanceM) {
        double angularDist = distanceM / EARTH_RADIUS_M;
        double theta = Math.toRadians(bearingDeg);
        double phi1 = Math.toRadians(lat);
        double lambda1 = Math.toRadians(lon);

        double sinPhi2 = Math.sin(phi1) * Math.cos(angularDist)
                + Math.cos(phi1) * Math.sin(angularDist) * Math.cos(theta);
        double phi2 = Math.asin(Math.max(-1.0, Math.min(1.0, sinPhi2)));
        double lambda2 = lambda1 + Math.atan2(
                Math.sin(theta) * Math.sin(angularDist) * Math.cos(phi1),
                Math.cos(angularDist) - Math.sin(phi1) * Math.sin(phi2)
        );
        double lonDeg = normalizeLongitudeDelta(Math.toDegrees(lambda2));
        return new GeoPoint(Math.toDegrees(phi2), lonDeg);
    }

    public static EnuVector toEnuMeters(
            double lat, double lon, double altM,
            double refLat, double refLon, double refAltM) {
        double metersPerLatDeg = Math.toRadians(1.0) * EARTH_RADIUS_M;
        double metersPerLonDeg = metersPerLatDeg * Math.max(0.01, Math.cos(Math.toRadians(refLat)));
        double eastM = normalizeLongitudeDelta(lon - refLon) * metersPerLonDeg;
        double northM = (lat - refLat) * metersPerLatDeg;
        double upM = altM - refAltM;
        return new EnuVector(eastM, northM, upM);
    }

    public static GeoPoint3D fromEnuMeters(
            double eastM, double northM, double upM,
            double refLat, double refLon, double refAltM) {
        double metersPerLatDeg = Math.toRadians(1.0) * EARTH_RADIUS_M;
        double metersPerLonDeg = metersPerLatDeg * Math.max(0.01, Math.cos(Math.toRadians(refLat)));
        double lat = refLat + (northM / metersPerLatDeg);
        double lon = normalizeLongitudeDelta(refLon + (eastM / metersPerLonDeg));
        return new GeoPoint3D(lat, lon, refAltM + upM);
    }

    public static double normalizeLongitudeDelta(double deltaLonDeg) {
        double normalized = deltaLonDeg % 360.0;
        if (normalized > 180.0) {
            normalized -= 360.0;
        } else if (normalized < -180.0) {
            normalized += 360.0;
        }
        return normalized;
    }

    public static double polylineDistanceMeters(List<GeoPoint> points) {
        if (points == null || points.size() < 2) {
            return 0.0;
        }
        double total = 0.0;
        for (int i = 0; i < points.size() - 1; i++) {
            GeoPoint a = points.get(i);
            GeoPoint b = points.get(i + 1);
            if (a != null && b != null) {
                total += haversineMeters(a.lat(), a.lon(), b.lat(), b.lon());
            }
        }
        return total;
    }
}
