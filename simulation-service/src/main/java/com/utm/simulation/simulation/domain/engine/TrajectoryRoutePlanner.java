package com.utm.simulation.simulation.domain.engine;

import com.utm.simulation.simulation.domain.model.CachedSegment;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.domain.model.SimulationWaypoint;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.List;

public final class TrajectoryRoutePlanner {

    public void rerouteTo(SimulationSessionRuntime runtime, SimulationWaypoint destination) {
        reroutePath(runtime, List.of(
                new SimulationWaypoint(runtime.currentLat, runtime.currentLon, runtime.currentAlt),
                destination));
    }

    public void reroutePath(SimulationSessionRuntime runtime, List<SimulationWaypoint> path) {
        runtime.waypoints.clear();
        runtime.waypoints.addAll(path);
        UavKinematicsEngine.rebuildSegments(runtime);
        runtime.currentSegment = 0;
        runtime.distanceInSegment = 0.0;
        runtime.cumulativeTraveled = 0.0;
        runtime.lastYawRateRadPerSec = 0.0;
        for (CachedSegment seg : runtime.cachedSegments) {
            if (seg.horizM() > 0.5) {
                runtime.currentHeading = seg.bearingDeg();
                break;
            }
        }
    }

    public List<SimulationWaypoint> buildTakeoffClimbPath(
            SimulationSessionRuntime runtime,
            double targetClimbAlt,
            Double requestedAlt) {
        List<SimulationWaypoint> climbAndCruise = new ArrayList<>();
        climbAndCruise.add(new SimulationWaypoint(
                runtime.currentLat, runtime.currentLon, runtime.currentAlt, 4.0, 0, null));

        boolean canFollowPlannedTakeoff = requestedAlt == null
                && runtime.originalWaypoints.size() >= 2
                && GeoMath.haversineMeters(
                        runtime.currentLat, runtime.currentLon,
                        runtime.originalWaypoints.getFirst().lat(),
                        runtime.originalWaypoints.getFirst().lon()) <= 5.0;

        if (canFollowPlannedTakeoff) {
            for (int i = 1; i < runtime.originalWaypoints.size(); i++) {
                SimulationWaypoint origWp = runtime.originalWaypoints.get(i);
                double horiz = GeoMath.haversineMeters(
                        runtime.currentLat, runtime.currentLon, origWp.lat(), origWp.lon());
                if (horiz <= 2.0 && origWp.alt() <= runtime.currentAlt + 0.5) {
                    continue;
                }
                climbAndCruise.add(origWp);
            }
            return climbAndCruise;
        }

        double hSafe = Math.min(UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M, targetClimbAlt);
        if (runtime.currentAlt < hSafe - 0.5) {
            climbAndCruise.add(new SimulationWaypoint(
                    runtime.currentLat, runtime.currentLon, hSafe, 4.0, 0, null));
        }
        int firstDistantIdx = -1;
        for (int i = 0; i < runtime.originalWaypoints.size(); i++) {
            SimulationWaypoint wp = runtime.originalWaypoints.get(i);
            if (GeoMath.haversineMeters(runtime.currentLat, runtime.currentLon, wp.lat(), wp.lon()) > 2.0) {
                firstDistantIdx = i;
                break;
            }
        }
        if (firstDistantIdx >= 0 && targetClimbAlt > hSafe + 0.5) {
            SimulationWaypoint targetWp = runtime.originalWaypoints.get(firstDistantIdx);
            double dist = GeoMath.haversineMeters(
                    runtime.currentLat, runtime.currentLon, targetWp.lat(), targetWp.lon());
            if (dist >= UavKinematicsEngine.MIN_SLANT_LEG_DISTANCE_M) {
                double tocDist = Math.min(
                        (targetClimbAlt - hSafe) / UavKinematicsEngine.SLANT_CLIMB_GRADIENT, dist * 0.38);
                double frac = tocDist / dist;
                double tocLat = runtime.currentLat + frac * (targetWp.lat() - runtime.currentLat);
                double tocLon = runtime.currentLon + frac * (targetWp.lon() - runtime.currentLon);
                climbAndCruise.add(new SimulationWaypoint(
                        tocLat, tocLon, targetClimbAlt, runtime.cruiseSpeed, 0, null));
            } else {
                climbAndCruise.add(new SimulationWaypoint(
                        runtime.currentLat, runtime.currentLon, targetClimbAlt, 4.0, 0, null));
            }
            for (int i = firstDistantIdx; i < runtime.originalWaypoints.size(); i++) {
                climbAndCruise.add(runtime.originalWaypoints.get(i));
            }
        } else {
            climbAndCruise.add(new SimulationWaypoint(
                    runtime.currentLat, runtime.currentLon, targetClimbAlt, 4.0, 0, null));
        }
        return climbAndCruise;
    }

    public List<SimulationWaypoint> buildCustomRtlPath(
            SimulationSessionRuntime runtime,
            List<SimulationWaypoint> customWaypoints,
            double homeLat,
            double homeLon,
            double safeRtlAlt) {
        boolean includesTouchdown = !customWaypoints.isEmpty()
                && customWaypoints.getLast().alt() <= 2.0
                && GeoMath.haversineMeters(
                        customWaypoints.getLast().lat(), customWaypoints.getLast().lon(), homeLat, homeLon) <= 30.0;

        List<SimulationWaypoint> path = new ArrayList<>();
        path.add(new SimulationWaypoint(runtime.currentLat, runtime.currentLon, runtime.currentAlt));
        for (SimulationWaypoint wp : customWaypoints) {
            double wpAlt = (includesTouchdown || wp.alt() > 1.0) ? Math.max(0.0, wp.alt()) : safeRtlAlt;
            SimulationWaypoint prev = path.getLast();
            double legHorizM = GeoMath.haversineMeters(prev.lat(), prev.lon(), wp.lat(), wp.lon());
            double prevAlt = prev.alt();
            if (legHorizM <= 5.0 && Math.abs(wpAlt - prevAlt) <= 1.0) {
                continue;
            }
            double legSpeed = runtime.cruiseSpeed;
            if (legHorizM <= 5.0) {
                legSpeed = wpAlt < prevAlt
                        ? UavKinematicsEngine.MAX_CONTROLLED_DESCENT_MPS
                        : UavKinematicsEngine.MAX_CONTROLLED_CLIMB_MPS;
            }
            path.add(new SimulationWaypoint(wp.lat(), wp.lon(), wpAlt, legSpeed, 0, null));
        }

        if (includesTouchdown) {
            return path;
        }

        SimulationWaypoint last = path.getLast();
        double padApproachAlt = last.alt() > UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M + 1.0
                ? last.alt()
                : safeRtlAlt;
        if (path.size() >= 2
                && GeoMath.haversineMeters(last.lat(), last.lon(), homeLat, homeLon) <= 15.0) {
            SimulationWaypoint prev = path.get(path.size() - 2);
            if (GeoMath.haversineMeters(prev.lat(), prev.lon(), homeLat, homeLon)
                    >= UavKinematicsEngine.MIN_SLANT_LEG_DISTANCE_M) {
                path.removeLast();
            }
        }
        appendTwoPhasePadLanding(path, homeLat, homeLon, padApproachAlt, runtime.cruiseSpeed);
        return path;
    }

    public List<SimulationWaypoint> buildBacktrackReturnWaypoints(
            SimulationSessionRuntime runtime,
            double homeLat,
            double homeLon,
            double safeRtlAlt) {
        boolean returningToOriginPad = runtime.originWaypoint != null
                && GeoMath.haversineMeters(
                        homeLat, homeLon, runtime.originWaypoint.lat(), runtime.originWaypoint.lon()) <= 30.0;
        boolean hasPlannedBacktrack = returningToOriginPad
                && runtime.originalWaypoints != null
                && runtime.originalWaypoints.size() >= 3;
        List<SimulationWaypoint> path = new ArrayList<>();
        path.add(new SimulationWaypoint(runtime.currentLat, runtime.currentLon, runtime.currentAlt));

        double horizToHome = GeoMath.haversineMeters(runtime.currentLat, runtime.currentLon, homeLat, homeLon);
        boolean onInitialClimbSlant = false;
        if (horizToHome > 15.0) {
            int bestSegIdx = -1;
            if (hasPlannedBacktrack) {
                bestSegIdx = findClosestSegmentIndex(runtime);
                onInitialClimbSlant = bestSegIdx <= 1 && runtime.currentAlt >= UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M;
            }
            if (!onInitialClimbSlant && runtime.currentAlt < safeRtlAlt - 1.0) {
                path.add(new SimulationWaypoint(runtime.currentLat, runtime.currentLon, safeRtlAlt, 4.0, 0, null));
            }
            if (hasPlannedBacktrack) {
                int maxPassedIdx = bestSegIdx >= 0 ? bestSegIdx : runtime.originalWaypoints.size() - 2;
                for (int i = maxPassedIdx; i >= 1; i--) {
                    SimulationWaypoint wp = runtime.originalWaypoints.get(i);
                    double distFromCur = GeoMath.haversineMeters(
                            runtime.currentLat, runtime.currentLon, wp.lat(), wp.lon());
                    double distFromHome = GeoMath.haversineMeters(wp.lat(), wp.lon(), homeLat, homeLon);
                    if (distFromCur > 5.0 && distFromHome > 25.0) {
                        double legAlt = Math.max(wp.alt(), safeRtlAlt);
                        SimulationWaypoint prevAdded = path.getLast();
                        if (GeoMath.haversineMeters(prevAdded.lat(), prevAdded.lon(), wp.lat(), wp.lon()) > 5.0) {
                            path.add(new SimulationWaypoint(wp.lat(), wp.lon(), legAlt, runtime.cruiseSpeed, 0, null));
                        }
                    }
                }
            }
        }

        double approachAlt = horizToHome > 15.0 && !onInitialClimbSlant
                ? Math.max(path.getLast().alt(), safeRtlAlt)
                : runtime.currentAlt;
        appendTwoPhasePadLanding(path, homeLat, homeLon, approachAlt, runtime.cruiseSpeed);
        return path;
    }

    public List<SimulationWaypoint> buildDirectPadApproachPath(
            double startLat,
            double startLon,
            double startAlt,
            double padLat,
            double padLon,
            double safeAlt,
            double cruiseSpeed) {
        List<SimulationWaypoint> path = new ArrayList<>();
        path.add(new SimulationWaypoint(startLat, startLon, startAlt));
        double horizToPad = GeoMath.haversineMeters(startLat, startLon, padLat, padLon);
        if (horizToPad > 15.0 && startAlt < safeAlt - 1.0) {
            path.add(new SimulationWaypoint(
                    startLat, startLon, safeAlt, UavKinematicsEngine.MAX_CONTROLLED_CLIMB_MPS, 0, null));
        }
        double approachAlt = horizToPad > 15.0 ? Math.max(startAlt, safeAlt) : startAlt;
        appendTwoPhasePadLanding(path, padLat, padLon, approachAlt, cruiseSpeed);
        return path;
    }

    public void appendTwoPhasePadLanding(
            List<SimulationWaypoint> path,
            double padLat,
            double padLon,
            double approachAlt,
            double cruiseSpeed) {
        SimulationWaypoint last = path.getLast();
        double hSafe = Math.min(UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M, approachAlt);
        double horizToPad = GeoMath.haversineMeters(last.lat(), last.lon(), padLat, padLon);
        if (horizToPad >= UavKinematicsEngine.MIN_SLANT_LEG_DISTANCE_M && approachAlt > hSafe + 0.5) {
            double desiredSlantM = (approachAlt - hSafe) / UavKinematicsEngine.SLANT_CLIMB_GRADIENT;
            if (horizToPad > desiredSlantM + 5.0) {
                double fracFromPad = desiredSlantM / horizToPad;
                double todLat = padLat + fracFromPad * (last.lat() - padLat);
                double todLon = padLon + fracFromPad * (last.lon() - padLon);
                if (GeoMath.haversineMeters(last.lat(), last.lon(), todLat, todLon) > 2.0) {
                    path.add(new SimulationWaypoint(todLat, todLon, approachAlt, cruiseSpeed, 0, null));
                }
            }
            path.add(new SimulationWaypoint(padLat, padLon, hSafe, cruiseSpeed, 0, null));
            path.add(new SimulationWaypoint(
                    padLat, padLon, 0.0, UavKinematicsEngine.MAX_CONTROLLED_DESCENT_MPS, 0, null));
            return;
        }
        if (horizToPad > 2.0) {
            path.add(new SimulationWaypoint(padLat, padLon, approachAlt, cruiseSpeed, 0, null));
        }
        if (approachAlt > UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M + 1.0) {
            path.add(new SimulationWaypoint(
                    padLat, padLon, UavKinematicsEngine.TAKEOFF_SAFE_CLEARANCE_M,
                    UavKinematicsEngine.MAX_CONTROLLED_DESCENT_MPS, 0, null));
        }
        path.add(new SimulationWaypoint(
                padLat, padLon, 0.0, UavKinematicsEngine.MAX_CONTROLLED_DESCENT_MPS, 0, null));
    }

    public String resolveNearbyHubId(SimulationSessionRuntime runtime, double thresholdMeters) {
        if (runtime.arrivalHubId != null && !runtime.arrivalHubId.isBlank()
                && GeoMath.haversineMeters(runtime.currentLat, runtime.currentLon,
                        runtime.arrivalPadWaypoint.lat(), runtime.arrivalPadWaypoint.lon()) <= thresholdMeters) {
            return runtime.arrivalHubId;
        }
        if (runtime.departureHubId != null && !runtime.departureHubId.isBlank()
                && GeoMath.haversineMeters(runtime.currentLat, runtime.currentLon,
                        runtime.homePadWaypoint.lat(), runtime.homePadWaypoint.lon()) <= thresholdMeters) {
            return runtime.departureHubId;
        }
        return null;
    }

    private int findClosestSegmentIndex(SimulationSessionRuntime runtime) {
        int bestSegIdx = -1;
        double bestSegDistSq = Double.MAX_VALUE;
        double cosLat = Math.max(1e-6, Math.cos(Math.toRadians(runtime.currentLat)));
        double lonScale = 111320.0 * cosLat;
        for (int i = 0; i < runtime.originalWaypoints.size() - 1; i++) {
            SimulationWaypoint a = runtime.originalWaypoints.get(i);
            SimulationWaypoint b = runtime.originalWaypoints.get(i + 1);
            double ax = (a.lon() - runtime.currentLon) * lonScale;
            double ay = (a.lat() - runtime.currentLat) * 111320.0;
            double bx = (b.lon() - runtime.currentLon) * lonScale;
            double by = (b.lat() - runtime.currentLat) * 111320.0;
            double dx = bx - ax;
            double dy = by - ay;
            double lenSq = dx * dx + dy * dy;
            if (lenSq <= 4.0) {
                continue;
            }
            double t = Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / lenSq));
            double px = ax + t * dx;
            double py = ay + t * dy;
            double distSq = px * px + py * py;
            if (distSq < bestSegDistSq) {
                bestSegDistSq = distSq;
                bestSegIdx = i;
            }
        }
        return bestSegIdx;
    }
}
