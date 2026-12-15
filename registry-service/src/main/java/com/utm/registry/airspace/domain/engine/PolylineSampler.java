package com.utm.registry.airspace.domain.engine;

import com.utm.registry.airspace.domain.model.GeoCoordinate3D;
import com.utm.registry.airspace.domain.model.SampledPathPoint;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class PolylineSampler {

    public static final int MAX_SAMPLED_POINTS = 2_000;

    public double[] computePolylineBoundingBox(List<GeoCoordinate3D> points) {
        if (points == null || points.isEmpty()) {
            return null;
        }
        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;
        boolean found = false;
        for (GeoCoordinate3D pt : points) {
            if (pt == null) {
                continue;
            }
            if (pt.lat() < minLat) minLat = pt.lat();
            if (pt.lat() > maxLat) maxLat = pt.lat();
            if (pt.lon() < minLon) minLon = pt.lon();
            if (pt.lon() > maxLon) maxLon = pt.lon();
            found = true;
        }
        return found ? new double[]{minLat, maxLat, minLon, maxLon} : null;
    }

    public List<SampledPathPoint> samplePolyline(List<GeoCoordinate3D> points, double spacingM) {
        List<SampledPathPoint> sampledPoints = new ArrayList<>();
        if (points == null || points.isEmpty()) {
            return sampledPoints;
        }
        int segmentCount = points.size() - 1;
        double[] segDists = new double[segmentCount];
        double totalDist = 0.0;
        for (int i = 0; i < segmentCount; i++) {
            GeoCoordinate3D p1 = points.get(i);
            GeoCoordinate3D p2 = points.get(i + 1);
            segDists[i] = GeoMath.haversineMeters(p1.lat(), p1.lon(), p2.lat(), p2.lon());
            totalDist += segDists[i];
        }
        int[] stepsPerSegment = computeStepsPerSegment(points.size(), segDists, totalDist, Math.max(1.0, spacingM));
        double cumulativeDistance = 0.0;
        for (int i = 0; i < segmentCount; i++) {
            GeoCoordinate3D p1 = points.get(i);
            GeoCoordinate3D p2 = points.get(i + 1);
            double segDist = segDists[i];
            int steps = stepsPerSegment[i];
            for (int step = 0; step < steps; step++) {
                double fraction = (double) step / steps;
                sampledPoints.add(new SampledPathPoint(
                        p1.lat() + fraction * (p2.lat() - p1.lat()),
                        p1.lon() + fraction * (p2.lon() - p1.lon()),
                        p1.alt() + fraction * (p2.alt() - p1.alt()),
                        i,
                        cumulativeDistance + fraction * segDist));
            }
            cumulativeDistance += segDist;
        }
        GeoCoordinate3D last = points.getLast();
        sampledPoints.add(new SampledPathPoint(last.lat(), last.lon(), last.alt(), points.size() - 1, cumulativeDistance));
        return sampledPoints;
    }

    private int[] computeStepsPerSegment(int pointCount, double[] segDists, double totalDist, double safeSpacingM) {
        int segmentCount = segDists.length;
        int[] steps = new int[segmentCount];
        long totalPoints = 1;
        for (int i = 0; i < segmentCount; i++) {
            steps[i] = Math.max(1, (int) Math.ceil(segDists[i] / safeSpacingM));
            totalPoints += steps[i];
        }
        if (totalPoints <= MAX_SAMPLED_POINTS) {
            return steps;
        }
        if (pointCount >= MAX_SAMPLED_POINTS) {
            Arrays.fill(steps, 1);
            return steps;
        }
        int extraBudget = MAX_SAMPLED_POINTS - pointCount;
        double effectiveSpacing = Math.max(safeSpacingM, totalDist / extraBudget);
        long cappedTotal = 1;
        for (int i = 0; i < segmentCount; i++) {
            steps[i] = Math.max(1, (int) Math.ceil(segDists[i] / effectiveSpacing));
            cappedTotal += steps[i];
        }
        while (cappedTotal > MAX_SAMPLED_POINTS) {
            int maxIdx = -1;
            for (int i = 0; i < segmentCount; i++) {
                if (steps[i] > 1 && (maxIdx < 0 || steps[i] > steps[maxIdx])) {
                    maxIdx = i;
                }
            }
            if (maxIdx < 0) {
                break;
            }
            steps[maxIdx]--;
            cappedTotal--;
        }
        return steps;
    }
}
