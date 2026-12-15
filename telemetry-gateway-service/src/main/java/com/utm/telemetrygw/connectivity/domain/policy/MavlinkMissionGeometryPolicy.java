package com.utm.telemetrygw.connectivity.domain.policy;

import java.util.ArrayList;
import java.util.List;

public class MavlinkMissionGeometryPolicy {

    public static final double PX4_DEFAULT_MAX_DESCENT_SPEED_MS = 1.5;
    public static final double DESCENT_GLIDE_SPEED_MARGIN = 0.90;
    public static final double MIN_APPROACH_SPEED_MS = 2.5;
    public static final double DESCENT_SPEED_TRIGGER_RATIO = 0.85;
    public static final double MIN_SLOPED_DESCENT_DROP_M = 10.0;
    public static final double MIN_SLOPED_DESCENT_HORIZ_M = 15.0;
    public static final double APPROACH_DECEL_MPS2 = 2.0;
    public static final double APPROACH_DECEL_SETTLE_M = 15.0;
    public static final double MIN_DECEL_LEAD_M = 25.0;
    public static final double MAX_DECEL_LEAD_M = 120.0;
    public static final double MIN_DECEL_SPLIT_REMAINDER_M = 15.0;

    public double computeDescentSafeLegSpeed(
            double lat1, double lon1, double alt1,
            double lat2, double lon2, double alt2,
            double cruiseSpeed) {
        double dropM = alt1 - alt2;
        if (dropM < MIN_SLOPED_DESCENT_DROP_M) {
            return cruiseSpeed;
        }
        double horizM = horizontalDistanceMeters(lat1, lon1, lat2, lon2);
        if (horizM < MIN_SLOPED_DESCENT_HORIZ_M) {
            return cruiseSpeed;
        }
        double maxGlideHorizontalMs = PX4_DEFAULT_MAX_DESCENT_SPEED_MS * (horizM / dropM);
        double targetApproachMs = Math.max(MIN_APPROACH_SPEED_MS,
                Math.min(cruiseSpeed, maxGlideHorizontalMs * DESCENT_GLIDE_SPEED_MARGIN));
        if (targetApproachMs < cruiseSpeed * DESCENT_SPEED_TRIGGER_RATIO) {
            return Math.round(targetApproachMs * 10.0) / 10.0;
        }
        return cruiseSpeed;
    }

    public double computeDecelLeadMeters(double fromSpeedMs, double toSpeedMs) {
        double dvSq = Math.max(0.0, fromSpeedMs * fromSpeedMs - toSpeedMs * toSpeedMs);
        double brakingM = dvSq / (2.0 * APPROACH_DECEL_MPS2) + APPROACH_DECEL_SETTLE_M;
        return Math.max(MIN_DECEL_LEAD_M, Math.min(MAX_DECEL_LEAD_M, brakingM));
    }

    public List<double[]> normalizeExplicitPadWaypoints(
            List<double[]> explicitWaypoints,
            double padLat,
            double padLon,
            double safeAlt) {
        List<double[]> result = new ArrayList<>(explicitWaypoints.size() + 2);
        for (double[] wp : explicitWaypoints) {
            result.add(new double[]{wp[0], wp[1], wp.length >= 3 ? Math.max(0.0, wp[2]) : safeAlt});
        }
        double[] last = result.getLast();
        boolean endsAtTouchdown = last[2] <= 2.0
                && horizontalDistanceMeters(last[0], last[1], padLat, padLon) <= 30.0;
        if (!endsAtTouchdown) {
            double approachAlt = last[2] > 21.0 ? last[2] : safeAlt;
            double safeHoverAlt = Math.min(20.0, approachAlt);
            double horizM = horizontalDistanceMeters(last[0], last[1], padLat, padLon);
            if (horizM >= 80.0 && approachAlt > safeHoverAlt + 0.5) {
                double desiredSlantM = (approachAlt - safeHoverAlt) / 0.3;
                if (horizM > desiredSlantM + 5.0) {
                    double frac = desiredSlantM / horizM;
                    result.add(new double[]{
                            padLat + frac * (last[0] - padLat),
                            padLon + frac * (last[1] - padLon),
                            approachAlt
                    });
                }
            } else if (horizM > 2.0) {
                result.add(new double[]{padLat, padLon, approachAlt});
            }
            result.add(new double[]{padLat, padLon, safeHoverAlt});
            result.add(new double[]{padLat, padLon, 0.0});
        }
        return result;
    }

    public List<double[]> buildBacktrackWaypoints(
            boolean hasPosition,
            double currentLat,
            double currentLon,
            List<double[]> original,
            double homeLat,
            double homeLon,
            double safeRtlAlt) {
        boolean hasBacktrack = hasPosition
                && original != null
                && original.size() >= 3
                && horizontalDistanceMeters(homeLat, homeLon, original.getFirst()[0], original.getFirst()[1]) <= 50.0;
        if (!hasBacktrack) {
            return buildTwoPhasePadWaypoints(hasPosition, currentLat, currentLon, homeLat, homeLon, safeRtlAlt);
        }

        int bestSegIdx = -1;
        double bestSegDistSq = Double.MAX_VALUE;
        double metersPerDegLon = 111_320.0 * Math.max(0.1, Math.cos(Math.toRadians(currentLat)));
        for (int i = 0; i < original.size() - 1; i++) {
            double[] a = original.get(i);
            double[] b = original.get(i + 1);
            double segDx = (b[1] - a[1]) * metersPerDegLon;
            double segDy = (b[0] - a[0]) * 111_320.0;
            if (segDx * segDx + segDy * segDy <= 4.0) {
                continue;
            }
            double dSq = pointToSegmentDistanceSqMeters(
                    currentLat, currentLon, a[0], a[1], b[0], b[1], metersPerDegLon);
            if (dSq < bestSegDistSq) {
                bestSegDistSq = dSq;
                bestSegIdx = i;
            }
        }

        List<double[]> path = new ArrayList<>();
        double prevLat = currentLat;
        double prevLon = currentLon;
        double approachAlt = safeRtlAlt;
        int maxPassed = bestSegIdx >= 0 ? bestSegIdx : original.size() - 2;
        for (int i = maxPassed; i >= 1; i--) {
            double[] wp = original.get(i);
            double distFromCur = horizontalDistanceMeters(currentLat, currentLon, wp[0], wp[1]);
            double distFromHome = horizontalDistanceMeters(wp[0], wp[1], homeLat, homeLon);
            if (distFromCur > 5.0 && distFromHome > 25.0
                    && horizontalDistanceMeters(prevLat, prevLon, wp[0], wp[1]) > 5.0) {
                double legAlt = wp.length >= 3 && wp[2] > 20.0 ? Math.max(wp[2], safeRtlAlt) : safeRtlAlt;
                path.add(new double[]{wp[0], wp[1], legAlt});
                prevLat = wp[0];
                prevLon = wp[1];
                approachAlt = legAlt;
            }
        }

        double safeHoverAlt = Math.min(20.0, approachAlt);
        double horizM = horizontalDistanceMeters(prevLat, prevLon, homeLat, homeLon);
        if (horizM >= 80.0 && approachAlt > safeHoverAlt + 0.5) {
            double desiredSlantM = (approachAlt - safeHoverAlt) / 0.3;
            if (horizM > desiredSlantM + 5.0) {
                double frac = desiredSlantM / horizM;
                path.add(new double[]{
                        homeLat + frac * (prevLat - homeLat),
                        homeLon + frac * (prevLon - homeLon),
                        approachAlt
                });
            }
        } else if (horizM > 2.0) {
            path.add(new double[]{homeLat, homeLon, approachAlt});
        }
        path.add(new double[]{homeLat, homeLon, safeHoverAlt});
        path.add(new double[]{homeLat, homeLon, 0.0});
        return path;
    }

    public List<double[]> buildTwoPhasePadWaypoints(
            boolean hasPosition,
            double currentLat,
            double currentLon,
            double padLat,
            double padLon,
            double safeAlt) {
        double safeHoverAlt = Math.min(20.0, safeAlt);
        List<double[]> waypoints = new ArrayList<>(4);
        if (hasPosition) {
            double horizM = horizontalDistanceMeters(currentLat, currentLon, padLat, padLon);
            if (horizM >= 80.0 && safeAlt > safeHoverAlt + 0.5) {
                double desiredSlantM = (safeAlt - safeHoverAlt) / 0.3;
                if (horizM > desiredSlantM + 5.0) {
                    double frac = desiredSlantM / horizM;
                    waypoints.add(new double[]{
                            padLat + frac * (currentLat - padLat),
                            padLon + frac * (currentLon - padLon),
                            safeAlt
                    });
                }
            } else if (horizM > 2.0) {
                waypoints.add(new double[]{padLat, padLon, safeAlt});
            }
        } else {
            waypoints.add(new double[]{padLat, padLon, safeAlt});
        }
        waypoints.add(new double[]{padLat, padLon, safeHoverAlt});
        waypoints.add(new double[]{padLat, padLon, 0.0});
        return waypoints;
    }

    public List<double[]> buildRemainingAltitudeAdjustedWaypoints(
            boolean hasPosition,
            double currentLat,
            double currentLon,
            int currentMissionSeq,
            List<double[]> active,
            double targetAltAgl) {
        if (active == null || active.isEmpty()) {
            return List.of();
        }
        int size = active.size();
        int startIdx = Math.min(Math.max(0, currentMissionSeq), size - 1);
        if (startIdx == 0 && size >= 2 && active.get(0)[2] <= 25.0 && hasPosition
                && horizontalDistanceMeters(currentLat, currentLon, active.get(0)[0], active.get(0)[1]) < 30.0) {
            startIdx = 1;
        }

        boolean hasFinalLand = active.getLast()[2] <= 2.0;
        int landIdx = hasFinalLand ? size - 1 : -1;
        boolean hasPadApproach = hasFinalLand && size >= 2 && active.get(size - 2)[2] <= 25.0
                && horizontalDistanceMeters(active.get(size - 2)[0], active.get(size - 2)[1],
                        active.getLast()[0], active.getLast()[1]) <= 5.0;
        int approachIdx = hasPadApproach ? size - 2 : -1;

        List<double[]> updated = new ArrayList<>(size - startIdx + 1);
        boolean cruiseModified = false;
        for (int i = startIdx; i < size; i++) {
            double[] wp = active.get(i);
            if (i == landIdx) {
                updated.add(new double[]{wp[0], wp[1], wp[2]});
            } else if (i == approachIdx) {
                updated.add(new double[]{wp[0], wp[1], Math.min(20.0, targetAltAgl)});
            } else {
                updated.add(new double[]{wp[0], wp[1], targetAltAgl});
                cruiseModified = true;
            }
        }
        if (!cruiseModified && hasPosition) {
            updated.addFirst(new double[]{currentLat, currentLon, targetAltAgl});
        }
        return updated;
    }

    public List<double[]> selectForwardRejoinWaypoints(
            boolean hasPosition,
            double currentLat,
            double currentLon,
            int currentMissionSeq,
            List<double[]> original) {
        int size = original.size();
        if (size <= 1) {
            return copyWaypoints(original);
        }
        int rejoinIdx;
        if (!hasPosition) {
            rejoinIdx = Math.min(Math.max(1, currentMissionSeq), size - 1);
        } else {
            double metersPerDegLon = 111_320.0 * Math.max(0.1, Math.cos(Math.toRadians(currentLat)));
            double bestDistSq = Double.MAX_VALUE;
            int bestSegIdx = 0;
            for (int i = 0; i < size - 1; i++) {
                double[] a = original.get(i);
                double[] b = original.get(i + 1);
                double dSq = pointToSegmentDistanceSqMeters(
                        currentLat, currentLon, a[0], a[1], b[0], b[1], metersPerDegLon);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestSegIdx = i;
                }
            }
            rejoinIdx = Math.min(bestSegIdx + 1, size - 1);
            boolean hasPadApproach = size >= 3 && original.get(size - 1)[2] <= 2.0 && original.get(size - 2)[2] <= 25.0
                    && horizontalDistanceMeters(original.get(size - 2)[0], original.get(size - 2)[1],
                            original.get(size - 1)[0], original.get(size - 1)[1]) <= 5.0;
            if (hasPadApproach && rejoinIdx == size - 1
                    && horizontalDistanceMeters(currentLat, currentLon,
                            original.get(size - 1)[0], original.get(size - 1)[1]) > 30.0) {
                rejoinIdx = size - 2;
            }
        }
        return copyWaypoints(original.subList(rejoinIdx, size));
    }

    public List<double[]> copyWaypoints(List<double[]> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return List.of();
        }
        List<double[]> copy = new ArrayList<>(waypoints.size());
        for (double[] wp : waypoints) {
            if (wp != null && wp.length >= 2) {
                copy.add(new double[]{wp[0], wp[1], wp.length >= 3 ? wp[2] : 50.0});
            }
        }
        return List.copyOf(copy);
    }

    public double horizontalDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earthRadiusM = 6_371_000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return earthRadiusM * c;
    }

    public double pointToSegmentDistanceSqMeters(
            double pLat, double pLon,
            double aLat, double aLon,
            double bLat, double bLon,
            double metersPerDegLon) {
        double metersPerDegLat = 111_320.0;
        double ax = (aLon - pLon) * metersPerDegLon;
        double ay = (aLat - pLat) * metersPerDegLat;
        double bx = (bLon - pLon) * metersPerDegLon;
        double by = (bLat - pLat) * metersPerDegLat;
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        double t = lenSq > 1e-6 ? Math.max(0.0, Math.min(1.0, -(ax * dx + ay * dy) / lenSq)) : 0.0;
        double projX = ax + t * dx;
        double projY = ay + t * dy;
        return projX * projX + projY * projY;
    }
}
