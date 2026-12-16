package com.utm.contracts.trajectory;

import com.utm.contracts.trajectory.Trajectory4DEngine.Waypoint3D;

import java.util.List;

public record TrajectoryAabbBounds(
        double minLat,
        double maxLat,
        double minLon,
        double maxLon,
        double minAlt,
        double maxAlt
) {
    public static final double METERS_PER_DEGREE_CONSERVATIVE = 110_000.0;
    public static final double HORIZONTAL_SAFETY_FACTOR = 1.05;
    public static final double DEGREE_EPSILON = 1e-6;
    public static final double VERTICAL_EPSILON_M = 1e-6;
    public static final double POLAR_BYPASS_LAT_DEG = 89.0;

    public static TrajectoryAabbBounds fromWaypoints(List<Waypoint3D> points) {
        Waypoint3D first = points.get(0);
        double minLat = first.lat();
        double maxLat = first.lat();
        double minLon = first.lon();
        double maxLon = first.lon();
        double minAlt = first.altitudeM();
        double maxAlt = first.altitudeM();
        for (int i = 1, n = points.size(); i < n; i++) {
            Waypoint3D cur = points.get(i);
            double lat = cur.lat();
            double lon = cur.lon();
            double alt = cur.altitudeM();
            if (lat < minLat) minLat = lat;
            if (lat > maxLat) maxLat = lat;
            if (lon < minLon) minLon = lon;
            if (lon > maxLon) maxLon = lon;
            if (alt < minAlt) minAlt = alt;
            if (alt > maxAlt) maxAlt = alt;
        }
        return new TrajectoryAabbBounds(minLat, maxLat, minLon, maxLon, minAlt, maxAlt);
    }

    public boolean overlapsWaypoints(List<Waypoint3D> points, double horizMarginM, double vertMarginM) {
        Waypoint3D first = points.get(0);
        double bMinLat = first.lat();
        double bMaxLat = first.lat();
        double bMinLon = first.lon();
        double bMaxLon = first.lon();
        double bMinAlt = first.altitudeM();
        double bMaxAlt = first.altitudeM();
        for (int i = 1, n = points.size(); i < n; i++) {
            Waypoint3D cur = points.get(i);
            double lat = cur.lat();
            double lon = cur.lon();
            double alt = cur.altitudeM();
            if (lat < bMinLat) bMinLat = lat;
            if (lat > bMaxLat) bMaxLat = lat;
            if (lon < bMinLon) bMinLon = lon;
            if (lon > bMaxLon) bMaxLon = lon;
            if (alt < bMinAlt) bMinAlt = alt;
            if (alt > bMaxAlt) bMaxAlt = alt;
        }
        return overlaps(
                minLat, maxLat, minLon, maxLon, minAlt, maxAlt,
                bMinLat, bMaxLat, bMinLon, bMaxLon, bMinAlt, bMaxAlt,
                horizMarginM, vertMarginM);
    }

    public static boolean overlaps(
            double aMinLat, double aMaxLat, double aMinLon, double aMaxLon, double aMinAlt, double aMaxAlt,
            double bMinLat, double bMaxLat, double bMinLon, double bMaxLon, double bMinAlt, double bMaxAlt,
            double horizMarginM, double vertMarginM) {
        double vertPad = vertMarginM + VERTICAL_EPSILON_M;
        if (aMaxAlt + vertPad < bMinAlt || bMaxAlt + vertPad < aMinAlt) {
            return false;
        }
        double latPad = latPadDeg(horizMarginM);
        if (aMaxLat + latPad < bMinLat || bMaxLat + latPad < aMinLat) {
            return false;
        }
        double maxAbsLat = Math.max(
                Math.max(Math.abs(aMinLat), Math.abs(aMaxLat)),
                Math.max(Math.abs(bMinLat), Math.abs(bMaxLat)));
        if (maxAbsLat >= POLAR_BYPASS_LAT_DEG
                || spansAntimeridian(aMinLon, aMaxLon)
                || spansAntimeridian(bMinLon, bMaxLon)
                || Math.abs(aMinLon - bMaxLon) > 180.0
                || Math.abs(bMinLon - aMaxLon) > 180.0) {
            return true;
        }
        double lonPad = lonPadDeg(horizMarginM, maxAbsLat);
        return !(aMaxLon + lonPad < bMinLon || bMaxLon + lonPad < aMinLon);
    }

    public static double latPadDeg(double horizontalMarginM) {
        return (horizontalMarginM * HORIZONTAL_SAFETY_FACTOR) / METERS_PER_DEGREE_CONSERVATIVE + DEGREE_EPSILON;
    }

    public static double lonPadDeg(double horizontalMarginM, double maxAbsLatDeg) {
        return (horizontalMarginM * HORIZONTAL_SAFETY_FACTOR)
                / (METERS_PER_DEGREE_CONSERVATIVE * Math.cos(Math.toRadians(maxAbsLatDeg)))
                + DEGREE_EPSILON;
    }

    public static boolean spansAntimeridian(double minLon, double maxLon) {
        return (maxLon - minLon) > 180.0;
    }
}
