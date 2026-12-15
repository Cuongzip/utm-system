package com.utm.intelligence.foresight.domain.model;

import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.SegmentProjection;
import com.utm.starter.math.GeoMath;

import java.util.List;

public final class ForesightGeoMath {

    private ForesightGeoMath() {
    }

    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        return GeoMath.haversineMeters(lat1, lon1, lat2, lon2);
    }

    public static double angularDiffDeg(double aDeg, double bDeg) {
        return Math.abs(((aDeg - bDeg) % 360.0 + 540.0) % 360.0 - 180.0);
    }

    public static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2)
                - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
    }

    public static ForesightAgent advance(ForesightAgent o, double dtSec) {
        double distance = o.speedMps() * dtSec;
        GeoPoint moved = moveAlongBearing(o.lat(), o.lon(), o.headingDeg(), distance);
        double newAlt = o.altitudeM() + o.verticalSpeedMps() * dtSec;
        return new ForesightAgent(
                o.id(), o.kind(), o.label(), moved.lat(), moved.lon(), newAlt,
                o.headingDeg(), o.speedMps(), o.verticalSpeedMps());
    }

    public static GeoPoint moveAlongBearing(double latDeg, double lonDeg, double bearingDegVal, double distanceM) {
        double angular = distanceM / ForesightConstants.EARTH_RADIUS_M;
        double brng = Math.toRadians(bearingDegVal);
        double lat1 = Math.toRadians(latDeg);
        double lon1 = Math.toRadians(lonDeg);

        double lat2 = Math.asin(Math.sin(lat1) * Math.cos(angular)
                + Math.cos(lat1) * Math.sin(angular) * Math.cos(brng));
        double lon2 = lon1 + Math.atan2(
                Math.sin(brng) * Math.sin(angular) * Math.cos(lat1),
                Math.cos(angular) - Math.sin(lat1) * Math.sin(lat2));

        double newLat = Math.toDegrees(lat2);
        double newLon = ((Math.toDegrees(lon2) + 540.0) % 360.0) - 180.0;
        return new GeoPoint(newLat, newLon);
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

    public static SegmentProjection projectOntoSegment(double pLat, double pLon, GeoPoint a, GeoPoint b) {
        double cosRef = Math.max(0.1, Math.cos(Math.toRadians(pLat)));
        double ax = (a.lon() - pLon) * 111320.0 * cosRef;
        double ay = (a.lat() - pLat) * 111320.0;
        double bx = (b.lon() - pLon) * 111320.0 * cosRef;
        double by = (b.lat() - pLat) * 111320.0;
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        if (lenSq < 1.0) {
            return new SegmentProjection(Math.hypot(ax, ay), 0.0);
        }
        double t = Math.max(0.0, Math.min(1.0, (-(ax * dx + ay * dy)) / lenSq));
        return new SegmentProjection(Math.hypot(ax + t * dx, ay + t * dy), t);
    }

    public static double computeNextAltitudeValue(
            double currentAlt, double verticalSpeedMps, double dtSec, double targetAltitudeM) {
        double rawAlt = currentAlt + verticalSpeedMps * dtSec;
        if (Math.abs(verticalSpeedMps) < 1e-4) {
            return rawAlt;
        }
        if (verticalSpeedMps > 0.0 && currentAlt <= targetAltitudeM + 0.5 && rawAlt >= targetAltitudeM) {
            return targetAltitudeM;
        }
        if (verticalSpeedMps < 0.0 && currentAlt >= targetAltitudeM - 0.5 && rawAlt <= targetAltitudeM) {
            return targetAltitudeM;
        }
        return rawAlt;
    }

    public static boolean isHorizontallyConvergingWithinBuffer(
            ForesightAgent a, ForesightAgent b, double bufferM, double maxTcpaSec) {
        double latRad = Math.toRadians((a.lat() + b.lat()) / 2.0);
        double dx = Math.toRadians(b.lon() - a.lon()) * ForesightConstants.EARTH_RADIUS_M * Math.cos(latRad);
        double dy = Math.toRadians(b.lat() - a.lat()) * ForesightConstants.EARTH_RADIUS_M;
        if (Math.hypot(dx, dy) < bufferM) {
            return true;
        }
        double vx1 = a.speedMps() * Math.sin(Math.toRadians(a.headingDeg()));
        double vy1 = a.speedMps() * Math.cos(Math.toRadians(a.headingDeg()));
        double vx2 = b.speedMps() * Math.sin(Math.toRadians(b.headingDeg()));
        double vy2 = b.speedMps() * Math.cos(Math.toRadians(b.headingDeg()));
        double dvx = vx2 - vx1;
        double dvy = vy2 - vy1;
        double vrelSq = dvx * dvx + dvy * dvy;
        if (vrelSq < 0.01) {
            return false;
        }
        double tcpa = -(dx * dvx + dy * dvy) / vrelSq;
        if (tcpa <= 0.0 || tcpa > maxTcpaSec) {
            return false;
        }
        return Math.hypot(dx + dvx * tcpa, dy + dvy * tcpa) < bufferM;
    }

    public static double minClearanceAgainstStates(
            String excludeObjectId, double lat, double lon, List<AgentState> allStates) {
        double minDistSq = Double.MAX_VALUE;
        if (allStates == null) {
            return Double.MAX_VALUE;
        }
        double metersPerDegLon = ForesightConstants.METERS_PER_DEG_LAT * Math.max(0.1, Math.cos(Math.toRadians(lat)));
        for (AgentState otherState : allStates) {
            if (otherState == null || otherState.object() == null
                    || (excludeObjectId != null && excludeObjectId.equals(otherState.object().id()))) {
                continue;
            }
            ForesightAgent other = otherState.object();
            double dy = (other.lat() - lat) * ForesightConstants.METERS_PER_DEG_LAT;
            double dx = (other.lon() - lon) * metersPerDegLon;
            double dSq = dx * dx + dy * dy;
            if (dSq < minDistSq) {
                minDistSq = dSq;
            }
        }
        return minDistSq == Double.MAX_VALUE ? Double.MAX_VALUE : Math.sqrt(minDistSq);
    }

    public static GeoPoint findNearestTrafficMidpoint(ForesightAgent self, List<AgentState> allStates) {
        if (self == null || allStates == null) {
            return null;
        }
        ForesightAgent nearest = null;
        double bestDist = Double.MAX_VALUE;
        for (AgentState otherState : allStates) {
            if (otherState == null || otherState.object() == null || self.id().equals(otherState.object().id())) {
                continue;
            }
            double dist = haversineMeters(
                    self.lat(), self.lon(), otherState.object().lat(), otherState.object().lon());
            if (dist < bestDist) {
                bestDist = dist;
                nearest = otherState.object();
            }
        }
        if (nearest == null || bestDist > 6000.0) {
            return null;
        }
        return new GeoPoint((self.lat() + nearest.lat()) / 2.0, (self.lon() + nearest.lon()) / 2.0);
    }

    public static double computeAddedBypassKm(
            ForesightAgent curObj, List<GeoPoint> bypassWaypoints, List<GeoPoint> remainingWps) {
        if (bypassWaypoints == null || bypassWaypoints.isEmpty()) {
            return 0.4;
        }
        if (remainingWps != null && remainingWps.size() >= 2) {
            GeoPoint nextOriginal = remainingWps.getFirst();
            GeoPoint rejoin = remainingWps.get(1);
            double origDist = haversineMeters(curObj.lat(), curObj.lon(), nextOriginal.lat(), nextOriginal.lon())
                    + haversineMeters(nextOriginal.lat(), nextOriginal.lon(), rejoin.lat(), rejoin.lon());
            double bypassDist = 0.0;
            double prevLat = curObj.lat();
            double prevLon = curObj.lon();
            for (GeoPoint wp : bypassWaypoints) {
                bypassDist += haversineMeters(prevLat, prevLon, wp.lat(), wp.lon());
                prevLat = wp.lat();
                prevLon = wp.lon();
            }
            bypassDist += haversineMeters(prevLat, prevLon, rejoin.lat(), rejoin.lon());
            return Math.max(0.1, (bypassDist - origDist) / 1000.0);
        }
        return 0.4;
    }

    public static AgentState findStateById(List<AgentState> states, String objectId) {
        if (states == null || objectId == null) {
            return null;
        }
        for (AgentState s : states) {
            if (s != null && s.object() != null && objectId.equals(s.object().id())) {
                return s;
            }
        }
        return null;
    }

    public static int findStateIndexById(List<AgentState> states, String objectId) {
        if (states == null || objectId == null) {
            return -1;
        }
        for (int i = 0; i < states.size(); i++) {
            AgentState s = states.get(i);
            if (s != null && s.object() != null && objectId.equals(s.object().id())) {
                return i;
            }
        }
        return -1;
    }

    public static boolean isMannedObject(String objectId) {
        return objectId != null && objectId.startsWith("adsb:");
    }
}
