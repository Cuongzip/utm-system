package com.utm.registry.airspace.domain.engine;

import com.utm.registry.airspace.domain.model.FlattenedPolygon;
import com.utm.registry.airspace.domain.model.FlattenedRing;
import com.utm.registry.airspace.domain.model.ParametricInterval;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

final class SegmentPolygonClipper {

    private static final double EPS = 1e-12;
    private static final double EDGE_AABB_PAD = 1e-8;
    private static final int POOL_SIZE = 8;
    private static final int POOL_MASK = POOL_SIZE - 1;
    private static final int INITIAL_SCRATCH_CAP = 32;
    private static final int MAX_POOLED_CAP = 256;
    private static final List<ParametricInterval> FULL_INTERVAL = List.of(new ParametricInterval(0.0, 1.0));
    private static final AtomicReferenceArray<CrossingScratch> SCRATCH_POOL = new AtomicReferenceArray<>(POOL_SIZE);

    private SegmentPolygonClipper() {
    }

    static List<ParametricInterval> clip(
            double lat1, double lon1, double lat2, double lon2,
            double tMin, double tMax, FlattenedPolygon polygon) {
        if (polygon == null || tMin > tMax) {
            return List.of();
        }
        double dLat = lat2 - lat1;
        double dLon = lon2 - lon1;
        double latA = lat1 + tMin * dLat;
        double lonA = lon1 + tMin * dLon;
        double latB = lat1 + tMax * dLat;
        double lonB = lon1 + tMax * dLon;
        double[] bbox = polygon.bbox();
        double segMinLat = Math.min(latA, latB);
        double segMaxLat = Math.max(latA, latB);
        double segMinLon = Math.min(lonA, lonB);
        double segMaxLon = Math.max(lonA, lonB);
        if (segMaxLat < bbox[0] - EPS || segMinLat > bbox[1] + EPS
                || segMaxLon < bbox[2] - EPS || segMinLon > bbox[3] + EPS) {
            return List.of();
        }
        if (tMax - tMin <= 1e-11 || (Math.abs(dLat) <= 1e-14 && Math.abs(dLon) <= 1e-14)) {
            double midT = 0.5 * (tMin + tMax);
            return PolygonSpatialEngine.containsPoint(lat1 + midT * dLat, lon1 + midT * dLon, polygon)
                    ? singleInterval(tMin, tMax) : List.of();
        }

        CrossingScratch scratch = null;
        try {
            FlattenedRing exterior = polygon.exterior();
            FlattenedRing[] holes = polygon.holes();
            scratch = collectRingCrossings(lat1, lon1, dLat, dLon, tMin, tMax,
                    segMinLat, segMaxLat, segMinLon, segMaxLon, exterior, null);

            if (scratch == null) {
                double midT = 0.5 * (tMin + tMax);
                double midLat = lat1 + midT * dLat;
                double midLon = lon1 + midT * dLon;
                if (!PolygonSpatialEngine.containsPointInRing(midLat, midLon, exterior)) {
                    return List.of();
                }
                for (FlattenedRing hole : holes) {
                    scratch = collectRingCrossings(lat1, lon1, dLat, dLon, tMin, tMax,
                            segMinLat, segMaxLat, segMinLon, segMaxLon, hole, scratch);
                }
                if (scratch == null) {
                    for (FlattenedRing hole : holes) {
                        if (PolygonSpatialEngine.containsPointInRing(midLat, midLon, hole)) {
                            return List.of();
                        }
                    }
                    return singleInterval(tMin, tMax);
                }
            } else {
                for (FlattenedRing hole : holes) {
                    scratch = collectRingCrossings(lat1, lon1, dLat, dLon, tMin, tMax,
                            segMinLat, segMaxLat, segMinLon, segMaxLon, hole, scratch);
                }
            }
            return buildIntervals(lat1, lon1, dLat, dLon, tMin, tMax, polygon, scratch);
        } finally {
            if (scratch != null) {
                releaseScratch(scratch);
            }
        }
    }

    private static List<ParametricInterval> buildIntervals(
            double lat1, double lon1, double dLat, double dLon,
            double tMin, double tMax, FlattenedPolygon polygon, CrossingScratch scratch) {
        double[] ts = scratch.ts;
        int n = scratch.count;
        if (n == 2) {
            if (ts[0] > ts[1]) {
                double tmp = ts[0];
                ts[0] = ts[1];
                ts[1] = tmp;
            }
        } else if (n > 2) {
            Arrays.sort(ts, 0, n);
        }

        double firstStart = 0.0;
        double firstEnd = 0.0;
        boolean hasFirst = false;
        List<ParametricInterval> multi = null;
        double prevT = tMin;

        for (int k = 0; k <= n; k++) {
            double nextT = (k < n) ? ts[k] : tMax;
            if (nextT - prevT <= 1e-11) {
                continue;
            }
            double midT = 0.5 * (prevT + nextT);
            if (PolygonSpatialEngine.containsPoint(lat1 + midT * dLat, lon1 + midT * dLon, polygon)) {
                if (multi == null) {
                    if (!hasFirst) {
                        firstStart = prevT;
                        firstEnd = nextT;
                        hasFirst = true;
                    } else if (Math.abs(firstEnd - prevT) <= 1e-9) {
                        firstEnd = nextT;
                    } else {
                        multi = new ArrayList<>(4);
                        multi.add(new ParametricInterval(firstStart, firstEnd));
                        multi.add(new ParametricInterval(prevT, nextT));
                    }
                } else {
                    int lastIdx = multi.size() - 1;
                    ParametricInterval last = multi.get(lastIdx);
                    if (Math.abs(last.end() - prevT) <= 1e-9) {
                        multi.set(lastIdx, new ParametricInterval(last.start(), nextT));
                    } else {
                        multi.add(new ParametricInterval(prevT, nextT));
                    }
                }
            }
            prevT = nextT;
        }
        if (multi != null) {
            return multi;
        }
        return hasFirst ? singleInterval(firstStart, firstEnd) : List.of();
    }

    private static CrossingScratch collectRingCrossings(
            double lat1, double lon1, double dLat, double dLon, double tMin, double tMax,
            double segMinLat, double segMaxLat, double segMinLon, double segMaxLon,
            FlattenedRing ring, CrossingScratch scratch) {
        if (ring == null || segMaxLat < ring.minLat() - EPS || segMinLat > ring.maxLat() + EPS
                || segMaxLon < ring.minLon() - EPS || segMinLon > ring.maxLon() + EPS) {
            return scratch;
        }
        double[] xs = ring.lons();
        double[] ys = ring.lats();
        int n = xs.length;
        double segLenSq = dLon * dLon + dLat * dLat;
        double collinearTol = -1.0;
        double padMinLat = segMinLat - EDGE_AABB_PAD;
        double padMaxLat = segMaxLat + EDGE_AABB_PAD;
        double padMinLon = segMinLon - EDGE_AABB_PAD;
        double padMaxLon = segMaxLon + EDGE_AABB_PAD;

        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            double cx = xs[i];
            double cy = ys[i];
            double nx = xs[next];
            double ny = ys[next];
            if ((cy < padMinLat && ny < padMinLat) || (cy > padMaxLat && ny > padMaxLat)
                    || (cx < padMinLon && nx < padMinLon) || (cx > padMaxLon && nx > padMaxLon)) {
                continue;
            }
            double ex = nx - cx;
            double ey = ny - cy;
            double rxs = dLon * ey - dLat * ex;
            double qpx = cx - lon1;
            double qpy = cy - lat1;
            if (Math.abs(rxs) > 1e-15) {
                double t = (qpx * ey - qpy * ex) / rxs;
                if (t < tMin - 1e-11 || t > tMax + 1e-11) {
                    continue;
                }
                double u = (qpx * dLat - qpy * dLon) / rxs;
                if (u < -1e-11 || u > 1.0 + 1e-11) {
                    continue;
                }
                if (scratch == null) {
                    scratch = borrowScratch();
                }
                scratch.add(Math.max(tMin, Math.min(tMax, t)));
            } else if (segLenSq > 1e-24) {
                if (collinearTol < 0.0) {
                    collinearTol = 1e-12 * Math.sqrt(segLenSq);
                }
                if (Math.abs(qpx * dLat - qpy * dLon) <= collinearTol) {
                    double tC = (qpx * dLon + qpy * dLat) / segLenSq;
                    double tD = ((nx - lon1) * dLon + (ny - lat1) * dLat) / segLenSq;
                    double lo = Math.max(tMin, Math.min(tC, tD));
                    double hi = Math.min(tMax, Math.max(tC, tD));
                    if (lo <= hi) {
                        if (scratch == null) {
                            scratch = borrowScratch();
                        }
                        scratch.add(lo);
                        scratch.add(hi);
                    }
                }
            }
        }
        return scratch;
    }

    private static List<ParametricInterval> singleInterval(double start, double end) {
        return (Double.doubleToRawLongBits(start) == 0L && end == 1.0)
                ? FULL_INTERVAL
                : List.of(new ParametricInterval(start, end));
    }

    private static CrossingScratch borrowScratch() {
        int slot = (int) (Thread.currentThread().threadId() & POOL_MASK);
        CrossingScratch pooled = SCRATCH_POOL.getAndSet(slot, null);
        return pooled != null ? pooled : new CrossingScratch();
    }

    private static void releaseScratch(CrossingScratch scratch) {
        scratch.count = 0;
        if (scratch.ts.length <= MAX_POOLED_CAP) {
            int slot = (int) (Thread.currentThread().threadId() & POOL_MASK);
            SCRATCH_POOL.compareAndSet(slot, null, scratch);
        }
    }

    private static final class CrossingScratch {
        double[] ts = new double[INITIAL_SCRATCH_CAP];
        int count;

        void add(double val) {
            int c = count;
            if (c == ts.length) {
                ts = Arrays.copyOf(ts, c * 2);
            }
            ts[c] = val;
            count = c + 1;
        }
    }
}
