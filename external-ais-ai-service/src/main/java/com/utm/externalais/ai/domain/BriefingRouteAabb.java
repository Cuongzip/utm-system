package com.utm.externalais.ai.domain;

import com.utm.contracts.trajectory.TrajectoryAabbBounds;
import com.utm.externalais.ai.domain.BriefingDomainModels.BriefingPoint;

import java.util.List;

record BriefingRouteAabb(
        double minLat,
        double maxLat,
        double minLon,
        double maxLon,
        double maxAbsLat,
        boolean validLatRange,
        boolean validLonRange) {

    private static final double MAX_SAFE_LON_PAD_DEG = 45.0;

    static BriefingRouteAabb from(List<BriefingPoint> pts) {
        BriefingPoint first = pts.get(0);
        double minLat = first.lat();
        double maxLat = first.lat();
        double minLon = first.lon();
        double maxLon = first.lon();
        for (int i = 1, n = pts.size(); i < n; i++) {
            BriefingPoint p = pts.get(i);
            double lat = p.lat();
            double lon = p.lon();
            if (lat < minLat) minLat = lat;
            if (lat > maxLat) maxLat = lat;
            if (lon < minLon) minLon = lon;
            if (lon > maxLon) maxLon = lon;
        }
        boolean validLat = Double.isFinite(minLat) && Double.isFinite(maxLat)
                && minLat >= -90.0 && maxLat <= 90.0;
        boolean validLon = validLat && Double.isFinite(minLon) && Double.isFinite(maxLon)
                && minLon >= -180.0 && maxLon <= 180.0
                && !TrajectoryAabbBounds.spansAntimeridian(minLon, maxLon);
        return new BriefingRouteAabb(
                minLat, maxLat, minLon, maxLon,
                Math.max(Math.abs(minLat), Math.abs(maxLat)),
                validLat, validLon);
    }

    boolean canCheckLat(double lat) {
        return validLatRange && Double.isFinite(lat) && lat >= -90.0 && lat <= 90.0;
    }

    double evaluateCandidate(double lat, double lon, double marginM, double latPad) {
        if (!canCheckLat(lat) || !Double.isFinite(latPad)) {
            return Double.POSITIVE_INFINITY;
        }
        if (lat + latPad < minLat || lat - latPad > maxLat) {
            return -1.0;
        }
        if (!validLonRange || !Double.isFinite(lon) || lon < -180.0 || lon > 180.0
                || Math.abs(lon - minLon) > 180.0 || Math.abs(maxLon - lon) > 180.0) {
            return Double.POSITIVE_INFINITY;
        }
        double peakAbsLat = Math.max(maxAbsLat, Math.abs(lat));
        if (peakAbsLat >= TrajectoryAabbBounds.POLAR_BYPASS_LAT_DEG) {
            return Double.POSITIVE_INFINITY;
        }
        double lonPad = TrajectoryAabbBounds.lonPadDeg(marginM, peakAbsLat);
        if (!Double.isFinite(lonPad) || lonPad >= MAX_SAFE_LON_PAD_DEG) {
            return Double.POSITIVE_INFINITY;
        }
        return (lon + lonPad < minLon || lon - lonPad > maxLon) ? -1.0 : lonPad;
    }
}
