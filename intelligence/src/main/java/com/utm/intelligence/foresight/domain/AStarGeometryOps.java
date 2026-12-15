package com.utm.intelligence.foresight.domain;

import java.util.Arrays;
import java.util.List;

public final class AStarGeometryOps {

    private static final double EPS = 1e-12;

    private AStarGeometryOps() {
    }

    public record EnuPoint(double x, double y) {
    }

    public record EnuRing(
            double[] xs,
            double[] ys,
            double minX,
            double maxX,
            double minY,
            double maxY) {
    }

    public record EnuPolygon(
            EnuRing exterior,
            EnuRing[] holes,
            double minX,
            double maxX,
            double minY,
            double maxY) {
    }

    public static boolean isEnuBlocked(
            double x, double y, List<EnuPolygon> polygons, double nfzBufferM, double nfzBufferSq) {
        for (EnuPolygon poly : polygons) {
            if (isEnuPointBlockedByPolygon(x, y, poly, nfzBufferM, nfzBufferSq)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isEnuPointBlockedByPolygon(
            double x, double y, EnuPolygon poly, double nfzBufferM, double nfzBufferSq) {
        if (x < poly.minX() - nfzBufferM || x > poly.maxX() + nfzBufferM
                || y < poly.minY() - nfzBufferM || y > poly.maxY() + nfzBufferM) {
            return false;
        }
        if (isPointInEnuPolygon(x, y, poly)) {
            return true;
        }
        if (nfzBufferSq > 0.0) {
            if (minDistSqToRingEdges(x, y, poly.exterior()) < nfzBufferSq) {
                return true;
            }
            for (EnuRing hole : poly.holes()) {
                if (x >= hole.minX() - nfzBufferM && x <= hole.maxX() + nfzBufferM
                        && y >= hole.minY() - nfzBufferM && y <= hole.maxY() + nfzBufferM
                        && minDistSqToRingEdges(x, y, hole) < nfzBufferSq) {
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean isPointInEnuPolygon(double px, double py, EnuPolygon poly) {
        if (!isPointInEnuRing(px, py, poly.exterior())) {
            return false;
        }
        for (EnuRing hole : poly.holes()) {
            if (isPointInEnuRing(px, py, hole)) {
                return false;
            }
        }
        return true;
    }

    public static boolean isPointInEnuRing(double px, double py, EnuRing ring) {
        if (px < ring.minX() || px > ring.maxX() || py < ring.minY() || py > ring.maxY()) {
            return false;
        }
        double[] xs = ring.xs();
        double[] ys = ring.ys();
        int n = xs.length;
        boolean inside = false;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = xs[i];
            double yi = ys[i];
            double xj = xs[j];
            double yj = ys[j];
            boolean intersect = ((yi > py) != (yj > py))
                    && (px < (xj - xi) * (py - yi) / (yj - yi) + xi);
            if (intersect) {
                inside = !inside;
            }
        }
        return inside;
    }

    public static boolean segmentEntersPolygonInterior(
            double ax, double ay, double bx, double by,
            double segMinX, double segMaxX, double segMinY, double segMaxY,
            EnuPolygon poly) {
        if (segMaxX < poly.minX() - EPS || segMinX > poly.maxX() + EPS
                || segMaxY < poly.minY() - EPS || segMinY > poly.maxY() + EPS) {
            return false;
        }
        double dx = bx - ax;
        double dy = by - ay;
        double[] ts = new double[16];
        int[] countBox = new int[] { 2 };
        ts[0] = 0.0;
        ts[1] = 1.0;

        ts = collectEnuRingCrossings(ax, ay, dx, dy, segMinX, segMaxX, segMinY, segMaxY,
                poly.exterior(), ts, countBox);
        for (EnuRing hole : poly.holes()) {
            ts = collectEnuRingCrossings(ax, ay, dx, dy, segMinX, segMaxX, segMinY, segMaxY,
                    hole, ts, countBox);
        }
        int count = countBox[0];
        Arrays.sort(ts, 0, count);
        double prevT = ts[0];
        for (int k = 1; k < count; k++) {
            double nextT = ts[k];
            if (nextT - prevT <= 1e-9) {
                continue;
            }
            double midT = 0.5 * (prevT + nextT);
            if (isPointInEnuPolygon(ax + midT * dx, ay + midT * dy, poly)) {
                return true;
            }
            prevT = nextT;
        }
        return false;
    }

    private static double[] collectEnuRingCrossings(
            double ax, double ay, double dx, double dy,
            double segMinX, double segMaxX, double segMinY, double segMaxY,
            EnuRing ring, double[] ts, int[] countBox) {
        if (segMaxX < ring.minX() - EPS || segMinX > ring.maxX() + EPS
                || segMaxY < ring.minY() - EPS || segMinY > ring.maxY() + EPS) {
            return ts;
        }
        double[] xs = ring.xs();
        double[] ys = ring.ys();
        int n = xs.length;
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            double cx = xs[i];
            double cy = ys[i];
            double ex = xs[next] - cx;
            double ey = ys[next] - cy;
            double rxs = dx * ey - dy * ex;
            if (Math.abs(rxs) <= 1e-12) {
                continue;
            }
            double qpx = cx - ax;
            double qpy = cy - ay;
            double t = (qpx * ey - qpy * ex) / rxs;
            if (t < -1e-9 || t > 1.0 + 1e-9) {
                continue;
            }
            double u = (qpx * dy - qpy * dx) / rxs;
            if (u < -1e-9 || u > 1.0 + 1e-9) {
                continue;
            }
            int c = countBox[0];
            if (c == ts.length) {
                ts = Arrays.copyOf(ts, ts.length * 2);
            }
            ts[c] = Math.max(0.0, Math.min(1.0, t));
            countBox[0] = c + 1;
        }
        return ts;
    }

    public static boolean ringWithinBufferOfSegment(
            double ax, double ay, double bx, double by, EnuRing ring, double buf, double bufferSq) {
        if (Math.max(ax, bx) < ring.minX() - buf || Math.min(ax, bx) > ring.maxX() + buf
                || Math.max(ay, by) < ring.minY() - buf || Math.min(ay, by) > ring.maxY() + buf) {
            return false;
        }
        double[] xs = ring.xs();
        double[] ys = ring.ys();
        int n = xs.length;
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            if (segmentToSegmentDistanceSq(ax, ay, bx, by, xs[i], ys[i], xs[next], ys[next]) < bufferSq) {
                return true;
            }
        }
        return false;
    }

    public static double minDistSqToRingEdges(double px, double py, EnuRing ring) {
        double minDistSq = Double.MAX_VALUE;
        double[] xs = ring.xs();
        double[] ys = ring.ys();
        int n = xs.length;
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            double dSq = pointToSegmentDistanceSq(px, py, xs[i], ys[i], xs[next], ys[next]);
            if (dSq < minDistSq) {
                minDistSq = dSq;
            }
        }
        return minDistSq;
    }

    public static double pointToSegmentDistanceSq(
            double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        if (lenSq < 1e-9) {
            double rx = px - ax;
            double ry = py - ay;
            return rx * rx + ry * ry;
        }
        double t = Math.max(0.0, Math.min(1.0, ((px - ax) * dx + (py - ay) * dy) / lenSq));
        double rx = px - (ax + t * dx);
        double ry = py - (ay + t * dy);
        return rx * rx + ry * ry;
    }

    public static double segmentToSegmentDistanceSq(
            double ax, double ay, double bx, double by,
            double cx, double cy, double dx, double dy) {
        if (segmentsIntersect(ax, ay, bx, by, cx, cy, dx, dy)) {
            return 0.0;
        }
        double d1 = pointToSegmentDistanceSq(ax, ay, cx, cy, dx, dy);
        double d2 = pointToSegmentDistanceSq(bx, by, cx, cy, dx, dy);
        double d3 = pointToSegmentDistanceSq(cx, cy, ax, ay, bx, by);
        double d4 = pointToSegmentDistanceSq(dx, dy, ax, ay, bx, by);
        return Math.min(Math.min(d1, d2), Math.min(d3, d4));
    }

    private static boolean segmentsIntersect(
            double ax, double ay, double bx, double by,
            double cx, double cy, double dx, double dy) {
        int o1 = orient(ax, ay, bx, by, cx, cy);
        int o2 = orient(ax, ay, bx, by, dx, dy);
        int o3 = orient(cx, cy, dx, dy, ax, ay);
        int o4 = orient(cx, cy, dx, dy, bx, by);
        if (o1 != o2 && o3 != o4) {
            return true;
        }
        if (o1 == 0 && onSeg(ax, ay, cx, cy, bx, by)) return true;
        if (o2 == 0 && onSeg(ax, ay, dx, dy, bx, by)) return true;
        if (o3 == 0 && onSeg(cx, cy, ax, ay, dx, dy)) return true;
        return o4 == 0 && onSeg(cx, cy, bx, by, dx, dy);
    }

    private static int orient(double px, double py, double qx, double qy, double rx, double ry) {
        double val = (qy - py) * (rx - qx) - (qx - px) * (ry - qy);
        if (Math.abs(val) <= 1e-9) {
            return 0;
        }
        return val > 0.0 ? 1 : 2;
    }

    private static boolean onSeg(double px, double py, double qx, double qy, double rx, double ry) {
        return qx <= Math.max(px, rx) + 1e-9 && qx >= Math.min(px, rx) - 1e-9
                && qy <= Math.max(py, ry) + 1e-9 && qy >= Math.min(py, ry) - 1e-9;
    }
}
