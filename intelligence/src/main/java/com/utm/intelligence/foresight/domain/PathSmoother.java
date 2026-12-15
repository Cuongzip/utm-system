package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.AStarGeometryOps.EnuPoint;
import com.utm.intelligence.foresight.domain.AStarGeometryOps.EnuPolygon;
import com.utm.intelligence.foresight.domain.AStarGeometryOps.EnuRing;

import java.util.ArrayList;
import java.util.List;

public final class PathSmoother {

    private final double nfzBufferM;
    private final double nfzBufferSq;

    public PathSmoother(double nfzBufferM) {
        this.nfzBufferM = Math.max(0.0, nfzBufferM);
        this.nfzBufferSq = this.nfzBufferM * this.nfzBufferM;
    }

    public List<EnuPoint> smoothAndCapIntermediate(
            List<EnuPoint> raw,
            EnuPoint startEnu,
            EnuPoint goalEnu,
            int maxIntermediate,
            List<EnuPolygon> polygons,
            EnuPoint cpaEnu,
            double cpaClearanceRadiusM) {
        List<EnuPoint> smoothed = smoothPath(raw, polygons, cpaEnu, cpaClearanceRadiusM);
        return capIntermediateWaypoints(
                smoothed, startEnu, goalEnu, maxIntermediate, polygons, cpaEnu, cpaClearanceRadiusM);
    }

    public List<EnuPoint> smoothPath(
            List<EnuPoint> raw,
            List<EnuPolygon> polygons,
            EnuPoint cpaEnu,
            double cpaClearanceRadiusM) {
        if (raw.size() <= 2) {
            return raw;
        }
        List<EnuPoint> smoothed = new ArrayList<>();
        int anchorIdx = 0;
        smoothed.add(raw.getFirst());

        while (anchorIdx < raw.size() - 1) {
            int farthest = anchorIdx + 1;
            for (int cand = raw.size() - 1; cand > anchorIdx + 1; cand--) {
                if (hasLineOfSight(raw.get(anchorIdx), raw.get(cand), polygons, cpaEnu, cpaClearanceRadiusM)) {
                    farthest = cand;
                    break;
                }
            }
            smoothed.add(raw.get(farthest));
            anchorIdx = farthest;
        }
        return smoothed;
    }

    public boolean hasLineOfSight(
            EnuPoint a,
            EnuPoint b,
            List<EnuPolygon> polygons,
            EnuPoint cpaEnu,
            double cpaClearanceRadiusM) {
        double ax = a.x();
        double ay = a.y();
        double bx = b.x();
        double by = b.y();
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        if (lenSq < 1e-6) {
            return true;
        }

        if (cpaEnu != null && cpaClearanceRadiusM > 1.0) {
            double cpaRSq = cpaClearanceRadiusM * cpaClearanceRadiusM;
            double daSq = (ax - cpaEnu.x()) * (ax - cpaEnu.x()) + (ay - cpaEnu.y()) * (ay - cpaEnu.y());
            double dbSq = (bx - cpaEnu.x()) * (bx - cpaEnu.x()) + (by - cpaEnu.y()) * (by - cpaEnu.y());
            if (daSq > cpaRSq && dbSq > cpaRSq
                    && AStarGeometryOps.pointToSegmentDistanceSq(cpaEnu.x(), cpaEnu.y(), ax, ay, bx, by) < cpaRSq) {
                return false;
            }
        }

        double segMinX = Math.min(ax, bx);
        double segMaxX = Math.max(ax, bx);
        double segMinY = Math.min(ay, by);
        double segMaxY = Math.max(ay, by);

        for (EnuPolygon poly : polygons) {
            if (segMaxX < poly.minX() - nfzBufferM || segMinX > poly.maxX() + nfzBufferM
                    || segMaxY < poly.minY() - nfzBufferM || segMinY > poly.maxY() + nfzBufferM) {
                continue;
            }
            if (AStarGeometryOps.segmentEntersPolygonInterior(
                    ax, ay, bx, by, segMinX, segMaxX, segMinY, segMaxY, poly)) {
                return false;
            }
            if (nfzBufferSq > 0.0) {
                double tStart = AStarGeometryOps.isEnuPointBlockedByPolygon(ax, ay, poly, nfzBufferM, nfzBufferSq)
                        ? 0.05
                        : 0.0;
                double tEnd = AStarGeometryOps.isEnuPointBlockedByPolygon(bx, by, poly, nfzBufferM, nfzBufferSq)
                        ? 0.95
                        : 1.0;
                if (tStart < tEnd) {
                    double sx1 = ax + tStart * dx;
                    double sy1 = ay + tStart * dy;
                    double sx2 = ax + tEnd * dx;
                    double sy2 = ay + tEnd * dy;
                    if (AStarGeometryOps.ringWithinBufferOfSegment(
                            sx1, sy1, sx2, sy2, poly.exterior(), nfzBufferM, nfzBufferSq)) {
                        return false;
                    }
                    for (EnuRing hole : poly.holes()) {
                        if (AStarGeometryOps.ringWithinBufferOfSegment(
                                sx1, sy1, sx2, sy2, hole, nfzBufferM, nfzBufferSq)) {
                            return false;
                        }
                    }
                }
            }
        }
        return true;
    }

    private List<EnuPoint> capIntermediateWaypoints(
            List<EnuPoint> smoothed,
            EnuPoint startEnu,
            EnuPoint goalEnu,
            int maxIntermediate,
            List<EnuPolygon> polygons,
            EnuPoint cpaEnu,
            double cpaClearanceRadiusM) {
        if (smoothed.size() <= 2) {
            return List.of();
        }
        List<EnuPoint> chain = new ArrayList<>(smoothed.size());
        chain.add(startEnu);
        for (int i = 1; i < smoothed.size() - 1; i++) {
            chain.add(smoothed.get(i));
        }
        chain.add(goalEnu);

        for (int i = 1; i < chain.size() - 1;) {
            EnuPoint p = chain.get(i);
            double distStartSq = (p.x() - startEnu.x()) * (p.x() - startEnu.x())
                    + (p.y() - startEnu.y()) * (p.y() - startEnu.y());
            double distGoalSq = (p.x() - goalEnu.x()) * (p.x() - goalEnu.x())
                    + (p.y() - goalEnu.y()) * (p.y() - goalEnu.y());
            if ((distStartSq <= 625.0 || distGoalSq <= 625.0)
                    && hasLineOfSight(chain.get(i - 1), chain.get(i + 1), polygons, cpaEnu, cpaClearanceRadiusM)) {
                chain.remove(i);
            } else {
                i++;
            }
        }

        while (chain.size() - 2 > maxIntermediate) {
            int bestDropIdx = -1;
            double bestDetourDelta = Double.POSITIVE_INFINITY;
            for (int i = 1; i < chain.size() - 1; i++) {
                EnuPoint prev = chain.get(i - 1);
                EnuPoint cur = chain.get(i);
                EnuPoint next = chain.get(i + 1);
                if (!hasLineOfSight(prev, next, polygons, cpaEnu, cpaClearanceRadiusM)) {
                    continue;
                }
                double detourDelta = Math.hypot(cur.x() - prev.x(), cur.y() - prev.y())
                        + Math.hypot(next.x() - cur.x(), next.y() - cur.y())
                        - Math.hypot(next.x() - prev.x(), next.y() - prev.y());
                if (detourDelta < bestDetourDelta) {
                    bestDetourDelta = detourDelta;
                    bestDropIdx = i;
                }
            }
            if (bestDropIdx < 0) {
                break;
            }
            chain.remove(bestDropIdx);
        }

        if (chain.size() <= 2) {
            return List.of();
        }
        return new ArrayList<>(chain.subList(1, chain.size() - 1));
    }
}
