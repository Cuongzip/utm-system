package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.FlightDomainModels.HubAnchorPoint;
import com.utm.flightops.flight.domain.model.FlightDomainModels.WaypointCoord;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.List;

public class HubRouteAnchoringEngine {

    public static final double HUB_ANCHOR_THRESHOLD_M = 30.0;
    public static final double DEFAULT_CRUISING_ALT_AGL = 50.0;
    public static final double TAKEOFF_SAFE_CLEARANCE_M = 20.0;
    public static final double SLANT_CLIMB_GRADIENT = 0.30;
    public static final double MIN_SLANT_LEG_DISTANCE_M = 80.0;
    public static final double MAX_WAYPOINT_SLANT_FRACTION = 0.45;
    public static final double MAX_DIRECT_HUB_SLANT_FRACTION = 0.38;

    public GeoJsonLineString ensureVerticalHubShafts(
            List<List<Double>> rawCoordinates,
            HubAnchorPoint depHub,
            HubAnchorPoint arrHub,
            Double cruisingAltitudeM) {
        List<List<Double>> raw = rawCoordinates != null ? rawCoordinates : List.of();
        double effectiveCruiseAlt = cruisingAltitudeM != null && cruisingAltitudeM > 0
                ? cruisingAltitudeM
                : DEFAULT_CRUISING_ALT_AGL;

        List<List<Double>> pts = new ArrayList<>();
        for (List<Double> c : raw) {
            if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                double z = c.size() >= 3 && c.get(2) != null ? Math.max(0.0, c.get(2)) : effectiveCruiseAlt;
                pts.add(List.of(c.get(0), c.get(1), z));
            }
        }
        if (pts.isEmpty()) {
            return GeoJsonLineString.empty();
        }

        boolean hasDepHub = depHub != null;
        boolean hasArrHub = arrHub != null;
        double expectedDepSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, effectiveCruiseAlt);
        boolean alreadyHasDepShaft = pts.size() >= 2
                && GeoMath.haversineMeters(pts.get(0).get(1), pts.get(0).get(0), pts.get(1).get(1), pts.get(1).get(0)) <= 2.0
                && pts.get(0).get(2) <= 1.0
                && pts.get(1).get(2) >= 5.0
                && pts.get(1).get(2) <= expectedDepSafe + 1.0
                && (!hasDepHub || GeoMath.haversineMeters(
                        depHub.lat(), depHub.lon(), pts.get(0).get(1), pts.get(0).get(0)) <= HUB_ANCHOR_THRESHOLD_M);

        boolean alreadyHasArrShaft = pts.size() >= 2
                && GeoMath.haversineMeters(
                        pts.get(pts.size() - 2).get(1), pts.get(pts.size() - 2).get(0),
                        pts.getLast().get(1), pts.getLast().get(0)) <= 2.0
                && pts.getLast().get(2) <= 1.0
                && pts.get(pts.size() - 2).get(2) >= 5.0
                && pts.get(pts.size() - 2).get(2) <= expectedDepSafe + 1.0
                && (!hasArrHub || GeoMath.haversineMeters(
                        arrHub.lat(), arrHub.lon(), pts.getLast().get(1), pts.getLast().get(0)) <= HUB_ANCHOR_THRESHOLD_M);

        if (alreadyHasDepShaft && alreadyHasArrShaft) {
            return GeoJsonLineString.of(pts);
        }

        List<WaypointCoord> intermediateWaypoints = new ArrayList<>();
        int lastIdx = pts.size() - 1;
        for (int i = 0; i < pts.size(); i++) {
            List<Double> p = pts.get(i);
            if (i <= 1 && hasDepHub && GeoMath.haversineMeters(
                    depHub.lat(), depHub.lon(), p.get(1), p.get(0)) <= HUB_ANCHOR_THRESHOLD_M) {
                continue;
            }
            if (i >= lastIdx - 1 && hasArrHub && GeoMath.haversineMeters(
                    arrHub.lat(), arrHub.lon(), p.get(1), p.get(0)) <= HUB_ANCHOR_THRESHOLD_M) {
                continue;
            }
            intermediateWaypoints.add(new WaypointCoord(p.get(1), p.get(0), p.get(2)));
        }

        List<List<Double>> rebuilt = anchorWaypointsWithHubs(
                intermediateWaypoints, depHub, arrHub, effectiveCruiseAlt);
        return rebuilt.size() >= 2 ? GeoJsonLineString.of(rebuilt) : GeoJsonLineString.of(pts);
    }

    public List<List<Double>> anchorWaypointsWithHubs(
            List<WaypointCoord> waypoints,
            HubAnchorPoint depHub,
            HubAnchorPoint arrHub,
            Double cruisingAltitudeM) {
        double fallbackAlt = cruisingAltitudeM != null && cruisingAltitudeM > 0
                ? cruisingAltitudeM
                : DEFAULT_CRUISING_ALT_AGL;

        boolean hasDep = depHub != null;
        boolean hasArr = arrHub != null;

        List<List<Double>> filteredPoints = new ArrayList<>();
        Double firstAirAlt = null;
        Double lastAirAlt = null;

        if (waypoints != null) {
            int lastWpIdx = waypoints.size() - 1;
            for (int i = 0; i < waypoints.size(); i++) {
                WaypointCoord wp = waypoints.get(i);
                if (wp == null) {
                    continue;
                }
                double lon = wp.lon();
                double lat = wp.lat();
                double alt = wp.alt() != null ? Math.max(0.0, wp.alt()) : fallbackAlt;

                if (i == 0 && hasDep && alt <= TAKEOFF_SAFE_CLEARANCE_M
                        && GeoMath.haversineMeters(depHub.lat(), depHub.lon(), lat, lon) <= HUB_ANCHOR_THRESHOLD_M) {
                    continue;
                }
                if (i == lastWpIdx && hasArr && alt <= TAKEOFF_SAFE_CLEARANCE_M
                        && GeoMath.haversineMeters(arrHub.lat(), arrHub.lon(), lat, lon) <= HUB_ANCHOR_THRESHOLD_M) {
                    continue;
                }
                if (alt > 0.0) {
                    if (firstAirAlt == null) {
                        firstAirAlt = alt;
                    }
                    lastAirAlt = alt;
                }
                filteredPoints.add(List.of(lon, lat, alt));
            }
        }

        double depCruiseAlt = firstAirAlt != null ? firstAirAlt : fallbackAlt;
        double arrCruiseAlt = lastAirAlt != null ? lastAirAlt : depCruiseAlt;
        boolean hasIntermediates = !filteredPoints.isEmpty();

        List<List<Double>> coords = new ArrayList<>();
        if (hasDep) {
            appendDepartureShaft(coords, depHub, arrHub, filteredPoints, depCruiseAlt, hasIntermediates);
        }
        appendIntermediatePoints(coords, filteredPoints, depCruiseAlt, arrCruiseAlt);
        if (hasArr) {
            appendArrivalShaft(coords, depHub, arrHub, filteredPoints, arrCruiseAlt, hasIntermediates);
        }
        return coords;
    }

    public List<List<Double>> updateRouteCruisingAltitude(List<List<Double>> existingCoords, double clampedAlt) {
        if (existingCoords == null || existingCoords.isEmpty()) {
            return List.of();
        }
        int n = existingCoords.size();
        boolean hasTwoPhaseDep = isTwoPhaseTerminal(existingCoords, 0, 1, 2);
        boolean hasTwoPhaseArr = isTwoPhaseTerminal(existingCoords, n - 1, n - 2, n - 3);

        List<List<Double>> updatedCoords = new ArrayList<>(n);
        for (int idx = 0; idx < n; idx++) {
            List<Double> coord = existingCoords.get(idx);
            if (coord != null && coord.size() >= 2) {
                double lon = coord.get(0);
                double lat = coord.get(1);
                double z = coord.size() >= 3 && coord.get(2) != null ? coord.get(2) : clampedAlt;
                double updatedZ;
                if (z <= 1.0) {
                    updatedZ = z;
                } else if ((idx == 1 && hasTwoPhaseDep) || (idx == n - 2 && hasTwoPhaseArr)) {
                    updatedZ = Math.min(TAKEOFF_SAFE_CLEARANCE_M, clampedAlt);
                } else {
                    updatedZ = clampedAlt;
                }
                updatedCoords.add(List.of(lon, lat, updatedZ));
            }
        }
        return updatedCoords;
    }

    public List<List<Double>> normalizeExplicitRthCorridor(
            List<List<Double>> explicitCorridor,
            double baseCruiseAlt) {
        if (explicitCorridor == null || explicitCorridor.size() < 2) {
            return List.of();
        }
        List<List<Double>> rthCorridor = new ArrayList<>();
        for (List<Double> pt : explicitCorridor) {
            if (pt != null && pt.size() >= 2 && pt.get(0) != null && pt.get(1) != null) {
                double ptAlt = (pt.size() >= 3 && pt.get(2) != null) ? pt.get(2) : baseCruiseAlt;
                rthCorridor.add(List.of(pt.get(0), pt.get(1), ptAlt));
            }
        }
        if (rthCorridor.size() >= 2 && rthCorridor.getLast().get(2) > 2.0) {
            List<Double> lastPt = rthCorridor.getLast();
            List<Double> prevPt = rthCorridor.get(rthCorridor.size() - 2);
            double lastAlt = lastPt.get(2);
            double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, lastAlt);
            double horizM = GeoMath.haversineMeters(prevPt.get(1), prevPt.get(0), lastPt.get(1), lastPt.get(0));
            if (horizM >= MIN_SLANT_LEG_DISTANCE_M && lastAlt > hSafe + 0.5) {
                double desiredSlantM = (lastAlt - hSafe) / SLANT_CLIMB_GRADIENT;
                rthCorridor.removeLast();
                if (horizM > desiredSlantM + 5.0) {
                    double fracFromDest = desiredSlantM / horizM;
                    double todLon = roundCoord(lastPt.get(0) + fracFromDest * (prevPt.get(0) - lastPt.get(0)));
                    double todLat = roundCoord(lastPt.get(1) + fracFromDest * (prevPt.get(1) - lastPt.get(1)));
                    if (GeoMath.haversineMeters(prevPt.get(1), prevPt.get(0), todLat, todLon) > 2.0) {
                        rthCorridor.add(List.of(todLon, todLat, lastAlt));
                    }
                }
            }
            rthCorridor.add(List.of(lastPt.get(0), lastPt.get(1), hSafe));
            rthCorridor.add(List.of(lastPt.get(0), lastPt.get(1), 0.0));
        }
        return rthCorridor;
    }

    private void appendDepartureShaft(
            List<List<Double>> coords,
            HubAnchorPoint depHub,
            HubAnchorPoint arrHub,
            List<List<Double>> filteredPoints,
            double depCruiseAlt,
            boolean hasIntermediates) {
        double depLat = depHub.lat();
        double depLon = depHub.lon();
        double hSafeDep = Math.min(TAKEOFF_SAFE_CLEARANCE_M, depCruiseAlt);
        coords.add(List.of(depLon, depLat, 0.0));
        coords.add(List.of(depLon, depLat, hSafeDep));

        Double targetLon = hasIntermediates ? filteredPoints.getFirst().get(0) : (arrHub != null ? arrHub.lon() : null);
        Double targetLat = hasIntermediates ? filteredPoints.getFirst().get(1) : (arrHub != null ? arrHub.lat() : null);
        if (targetLon != null && targetLat != null) {
            double distToTarget = GeoMath.haversineMeters(depLat, depLon, targetLat, targetLon);
            if (distToTarget <= 2.0) {
                boolean firstProvidesCruise = hasIntermediates
                        && Math.abs(filteredPoints.getFirst().get(2) - depCruiseAlt) <= 0.5;
                if (depCruiseAlt > hSafeDep + 0.5 && !firstProvidesCruise) {
                    coords.add(List.of(depLon, depLat, depCruiseAlt));
                }
            } else if (depCruiseAlt > hSafeDep + 0.5 && distToTarget >= MIN_SLANT_LEG_DISTANCE_M) {
                double maxFrac = hasIntermediates ? MAX_WAYPOINT_SLANT_FRACTION : MAX_DIRECT_HUB_SLANT_FRACTION;
                double desiredSlantM = (depCruiseAlt - hSafeDep) / SLANT_CLIMB_GRADIENT;
                double tocDistM = Math.min(desiredSlantM, distToTarget * maxFrac);
                double frac = tocDistM / distToTarget;
                double tocLon = roundCoord(depLon + frac * (targetLon - depLon));
                double tocLat = roundCoord(depLat + frac * (targetLat - depLat));
                boolean distinctFromDep = GeoMath.haversineMeters(depLat, depLon, tocLat, tocLon) > 2.0;
                boolean distinctFromTarget = !hasIntermediates
                        || GeoMath.haversineMeters(targetLat, targetLon, tocLat, tocLon) > 2.0;
                if (distinctFromDep && distinctFromTarget) {
                    coords.add(List.of(tocLon, tocLat, depCruiseAlt));
                }
            } else if (depCruiseAlt > hSafeDep + 0.5) {
                if (!hasIntermediates) {
                    coords.add(List.of(roundCoord((depLon + targetLon) / 2.0),
                            roundCoord((depLat + targetLat) / 2.0), depCruiseAlt));
                } else if ((depCruiseAlt - hSafeDep) / distToTarget > SLANT_CLIMB_GRADIENT) {
                    coords.add(List.of(depLon, depLat, depCruiseAlt));
                }
            }
        } else if (depCruiseAlt > hSafeDep + 0.5) {
            coords.add(List.of(depLon, depLat, depCruiseAlt));
        }
    }

    private void appendIntermediatePoints(
            List<List<Double>> coords,
            List<List<Double>> filteredPoints,
            double depCruiseAlt,
            double arrCruiseAlt) {
        for (int i = 0; i < filteredPoints.size(); i++) {
            List<Double> pt = filteredPoints.get(i);
            if (pt.get(2) <= 0.0) {
                double transitionAlt = !coords.isEmpty() && coords.getLast().get(2) > 0.0
                        ? coords.getLast().get(2)
                        : depCruiseAlt;
                coords.add(List.of(pt.get(0), pt.get(1), Math.min(TAKEOFF_SAFE_CLEARANCE_M, transitionAlt)));
                coords.add(List.of(pt.get(0), pt.get(1), 0.0));
                if (i < filteredPoints.size() - 1) {
                    double nextAlt = filteredPoints.get(i + 1).get(2) > 0.0
                            ? filteredPoints.get(i + 1).get(2)
                            : arrCruiseAlt;
                    coords.add(List.of(pt.get(0), pt.get(1), Math.min(TAKEOFF_SAFE_CLEARANCE_M, nextAlt)));
                }
            } else {
                coords.add(pt);
            }
        }
    }

    private void appendArrivalShaft(
            List<List<Double>> coords,
            HubAnchorPoint depHub,
            HubAnchorPoint arrHub,
            List<List<Double>> filteredPoints,
            double arrCruiseAlt,
            boolean hasIntermediates) {
        double arrLat = arrHub.lat();
        double arrLon = arrHub.lon();
        if (!coords.isEmpty()
                && coords.getLast().get(2) <= 0.0
                && GeoMath.haversineMeters(arrLat, arrLon, coords.getLast().get(1), coords.getLast().get(0))
                        <= HUB_ANCHOR_THRESHOLD_M) {
            return;
        }
        double hSafeArr = Math.min(TAKEOFF_SAFE_CLEARANCE_M, arrCruiseAlt);
        Double originLon = hasIntermediates ? filteredPoints.getLast().get(0) : (depHub != null ? depHub.lon() : null);
        Double originLat = hasIntermediates ? filteredPoints.getLast().get(1) : (depHub != null ? depHub.lat() : null);
        if (originLon != null && originLat != null) {
            double distFromOrigin = GeoMath.haversineMeters(originLat, originLon, arrLat, arrLon);
            if (distFromOrigin <= 2.0) {
                boolean alreadyAtArrCruise = !coords.isEmpty()
                        && GeoMath.haversineMeters(arrLat, arrLon, coords.getLast().get(1), coords.getLast().get(0)) <= 1.0
                        && Math.abs(coords.getLast().get(2) - arrCruiseAlt) <= 0.5;
                if (arrCruiseAlt > hSafeArr + 0.5 && !alreadyAtArrCruise) {
                    coords.add(List.of(arrLon, arrLat, arrCruiseAlt));
                }
            } else if (arrCruiseAlt > hSafeArr + 0.5 && distFromOrigin >= MIN_SLANT_LEG_DISTANCE_M) {
                double maxFrac = hasIntermediates ? MAX_WAYPOINT_SLANT_FRACTION : MAX_DIRECT_HUB_SLANT_FRACTION;
                double desiredSlantM = (arrCruiseAlt - hSafeArr) / SLANT_CLIMB_GRADIENT;
                double todDistFromArrM = Math.min(desiredSlantM, distFromOrigin * maxFrac);
                double fracFromArr = todDistFromArrM / distFromOrigin;
                double todLon = roundCoord(arrLon + fracFromArr * (originLon - arrLon));
                double todLat = roundCoord(arrLat + fracFromArr * (originLat - arrLat));
                boolean distinctFromArr = GeoMath.haversineMeters(arrLat, arrLon, todLat, todLon) > 2.0;
                boolean distinctFromOrigin = !hasIntermediates
                        || GeoMath.haversineMeters(originLat, originLon, todLat, todLon) > 2.0;
                if (distinctFromArr && distinctFromOrigin) {
                    coords.add(List.of(todLon, todLat, arrCruiseAlt));
                }
            } else if (hasIntermediates && arrCruiseAlt > hSafeArr + 0.5
                    && (arrCruiseAlt - hSafeArr) / distFromOrigin > SLANT_CLIMB_GRADIENT) {
                coords.add(List.of(arrLon, arrLat, arrCruiseAlt));
            }
        } else if (arrCruiseAlt > hSafeArr + 0.5) {
            coords.add(List.of(arrLon, arrLat, arrCruiseAlt));
        }
        coords.add(List.of(arrLon, arrLat, hSafeArr));
        coords.add(List.of(arrLon, arrLat, 0.0));
    }

    private static boolean isTwoPhaseTerminal(List<List<Double>> coords, int groundIdx, int safeIdx, int cruiseIdx) {
        if (coords.size() < 4) {
            return false;
        }
        List<Double> p0 = coords.get(groundIdx);
        List<Double> p1 = coords.get(safeIdx);
        List<Double> p2 = coords.get(cruiseIdx);
        return p0 != null && p0.size() >= 3 && p1 != null && p1.size() >= 3 && p2 != null && p2.size() >= 3
                && p0.get(2) != null && p0.get(2) <= 1.0
                && p1.get(2) != null && Math.abs(p1.get(2) - TAKEOFF_SAFE_CLEARANCE_M) <= 0.5
                && p2.get(2) != null && p2.get(2) > TAKEOFF_SAFE_CLEARANCE_M + 0.5
                && GeoMath.haversineMeters(p0.get(1), p0.get(0), p1.get(1), p1.get(0)) <= 2.0;
    }

    private static double roundCoord(double value) {
        return Math.round(value * 1e7) / 1e7;
    }
}
