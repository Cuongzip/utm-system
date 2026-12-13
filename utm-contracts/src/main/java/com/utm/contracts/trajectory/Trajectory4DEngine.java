package com.utm.contracts.trajectory;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class Trajectory4DEngine {

    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final double METERS_PER_DEGREE_CONSERVATIVE = 110_574.0;
    private static final double VERTICAL_DISTANCE_WEIGHT = 5.0;

    public enum ConflictSeverity {
        CRITICAL,
        HIGH,
        MEDIUM,
        LOW
    }

    public record Waypoint3D(double lat, double lon, double altitudeM) {
        public Waypoint3D {
            if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0) {
                throw new IllegalArgumentException("Latitude out of range [-90, 90]: " + lat);
            }
            if (!Double.isFinite(lon) || lon < -180.0 || lon > 180.0) {
                throw new IllegalArgumentException("Longitude out of range [-180, 180]: " + lon);
            }
            if (!Double.isFinite(altitudeM)) {
                throw new IllegalArgumentException("Altitude must be finite: " + altitudeM);
            }
        }
    }

    public record Trajectory4D(
            String flightId,
            List<Waypoint3D> waypoints,
            Instant startTime,
            Instant endTime,
            double corridorRadiusM,
            double altitudeBufferM
    ) {
        public Trajectory4D {
            Objects.requireNonNull(waypoints, "waypoints must not be null");
            Objects.requireNonNull(startTime, "startTime must not be null");
            Objects.requireNonNull(endTime, "endTime must not be null");
            waypoints = List.copyOf(waypoints);
            corridorRadiusM = corridorRadiusM > 0.0 ? corridorRadiusM : 15.0;
            altitudeBufferM = altitudeBufferM > 0.0 ? altitudeBufferM : 10.0;
        }

        public static Trajectory4D of(
                String flightId,
                List<Waypoint3D> waypoints,
                Instant startTime,
                Instant endTime) {
            return new Trajectory4D(flightId, waypoints, startTime, endTime, 15.0, 10.0);
        }
    }

    public record SeparationThresholds(
            double horizontalMinM,
            double verticalMinM,
            double criticalHorizontalM,
            double criticalVerticalM
    ) {
        public static final SeparationThresholds DEFAULT = new SeparationThresholds(150.0, 30.0, 50.0, 15.0);

        public SeparationThresholds {
            if (horizontalMinM <= 0.0 || verticalMinM <= 0.0) {
                throw new IllegalArgumentException("Separation thresholds must be positive");
            }
        }
    }

    public record TrajectoryConflict(
            String otherFlightId,
            Instant conflictTime,
            double horizontalDistanceM,
            double verticalDistanceM,
            double midLat,
            double midLon,
            double midAltitudeM,
            ConflictSeverity severity
    ) {
    }

    public record EvaluationResult(
            boolean clear,
            int evaluatedTrajectories,
            List<TrajectoryConflict> conflicts
    ) {
        public EvaluationResult {
            conflicts = conflicts == null ? List.of() : List.copyOf(conflicts);
        }
    }

    private record PrecomputedRoute(
            List<Waypoint3D> points,
            double[] cumulativeDistM,
            double totalDistM,
            double minLat,
            double maxLat,
            double minLon,
            double maxLon,
            double minAlt,
            double maxAlt
    ) {
    }

    private record RouteSegment4D(
            double tStart,
            double tEnd,
            double x0,
            double y0,
            double z0,
            double vx,
            double vy,
            double vz,
            double lat0,
            double lon0,
            double vLat,
            double vLon
    ) {
    }

    private record InstantCandidate(
            double timeSec,
            double horizDistM,
            double vertDistM,
            double combinedMetric,
            double midLat,
            double midLon,
            double midAlt
    ) {
    }

    public EvaluationResult evaluateAgainstMany(
            Trajectory4D candidate,
            Collection<Trajectory4D> others,
            SeparationThresholds thresholds) {
        Objects.requireNonNull(candidate, "candidate must not be null");
        SeparationThresholds effectiveThresholds = thresholds != null ? thresholds : SeparationThresholds.DEFAULT;
        if (candidate.waypoints().isEmpty() || !candidate.endTime().isAfter(candidate.startTime())
                || others == null || others.isEmpty()) {
            return new EvaluationResult(true, 0, List.of());
        }

        List<TrajectoryConflict> conflicts = new ArrayList<>();
        int evaluated = 0;
        for (Trajectory4D other : others) {
            if (other == null || other.waypoints().isEmpty() || !other.endTime().isAfter(other.startTime())) {
                continue;
            }
            if (candidate.flightId() != null && candidate.flightId().equals(other.flightId())) {
                continue;
            }
            evaluated++;
            evaluatePair(candidate, other, effectiveThresholds).ifPresent(conflicts::add);
        }
        return new EvaluationResult(conflicts.isEmpty(), evaluated, conflicts);
    }

    public Optional<TrajectoryConflict> evaluatePair(
            Trajectory4D candidate,
            Trajectory4D other,
            SeparationThresholds thresholds) {
        Objects.requireNonNull(candidate, "candidate must not be null");
        Objects.requireNonNull(other, "other must not be null");
        SeparationThresholds effectiveThresholds = thresholds != null ? thresholds : SeparationThresholds.DEFAULT;

        if (candidate.waypoints().isEmpty() || other.waypoints().isEmpty()) {
            return Optional.empty();
        }
        if (!candidate.endTime().isAfter(candidate.startTime()) || !other.endTime().isAfter(other.startTime())) {
            return Optional.empty();
        }

        Instant overlapStart = candidate.startTime().isAfter(other.startTime())
                ? candidate.startTime()
                : other.startTime();
        Instant overlapEnd = candidate.endTime().isBefore(other.endTime())
                ? candidate.endTime()
                : other.endTime();
        if (!overlapEnd.isAfter(overlapStart)) {
            return Optional.empty();
        }

        double effectiveHorizM = Math.max(
                effectiveThresholds.horizontalMinM(),
                candidate.corridorRadiusM() + other.corridorRadiusM());
        double effectiveVertM = Math.max(
                effectiveThresholds.verticalMinM(),
                candidate.altitudeBufferM() + other.altitudeBufferM());

        PrecomputedRoute routeA = precomputeRoute(candidate.waypoints());
        PrecomputedRoute routeB = precomputeRoute(other.waypoints());
        if (!routesOverlapAabb(routeA, routeB, effectiveHorizM, effectiveVertM)) {
            return Optional.empty();
        }

        Instant refTime = candidate.startTime();
        double candEndSec = secondsBetween(refTime, candidate.endTime());
        double otherStartSec = secondsBetween(refTime, other.startTime());
        double otherEndSec = secondsBetween(refTime, other.endTime());
        double ovStartSec = secondsBetween(refTime, overlapStart);
        double ovEndSec = secondsBetween(refTime, overlapEnd);

        double refLat = 0.5 * (routeA.minLat() + routeA.maxLat());
        double refLon = 0.5 * (routeA.minLon() + routeA.maxLon());
        double metersPerLatDeg = Math.toRadians(1.0) * EARTH_RADIUS_M;
        double metersPerLonDeg = metersPerLatDeg * Math.max(0.01, Math.cos(Math.toRadians(refLat)));

        List<RouteSegment4D> segmentsA = buildSegments(
                routeA, 0.0, candEndSec, refLat, refLon, metersPerLatDeg, metersPerLonDeg);
        List<RouteSegment4D> segmentsB = buildSegments(
                routeB, otherStartSec, otherEndSec, refLat, refLon, metersPerLatDeg, metersPerLonDeg);

        InstantCandidate worst = findWorstSegmentPairConflict(
                segmentsA, segmentsB, ovStartSec, ovEndSec, effectiveHorizM, effectiveVertM);
        if (worst == null) {
            return Optional.empty();
        }

        Instant conflictTime = refTime.plusNanos(Math.round(worst.timeSec() * 1_000_000_000.0));
        ConflictSeverity severity = classifySeverity(worst.horizDistM(), worst.vertDistM(), effectiveThresholds);
        return Optional.of(new TrajectoryConflict(
                other.flightId(),
                conflictTime,
                round1(worst.horizDistM()),
                round1(worst.vertDistM()),
                worst.midLat(),
                worst.midLon(),
                round1(worst.midAlt()),
                severity
        ));
    }

    private InstantCandidate findWorstSegmentPairConflict(
            List<RouteSegment4D> segsA,
            List<RouteSegment4D> segsB,
            double ovStartSec,
            double ovEndSec,
            double effectiveHorizM,
            double effectiveVertM) {
        int i = 0;
        int j = 0;
        int n1 = segsA.size();
        int n2 = segsB.size();
        InstantCandidate worst = null;
        double rEnuM = effectiveHorizM * 1.005 + 0.1;

        while (i < n1 && j < n2) {
            RouteSegment4D s1 = segsA.get(i);
            RouteSegment4D s2 = segsB.get(j);
            double tA = Math.max(ovStartSec, Math.max(s1.tStart(), s2.tStart()));
            double tB = Math.min(ovEndSec, Math.min(s1.tEnd(), s2.tEnd()));
            if (tB >= tA) {
                InstantCandidate cand = evaluateOverlappingSegments(
                        s1, s2, tA, tB, effectiveHorizM, effectiveVertM, rEnuM);
                if (cand != null && (worst == null || cand.combinedMetric() < worst.combinedMetric())) {
                    worst = cand;
                }
            }
            if (s1.tEnd() <= s2.tEnd()) {
                i++;
            } else {
                j++;
            }
        }
        return worst;
    }

    private InstantCandidate evaluateOverlappingSegments(
            RouteSegment4D s1,
            RouteSegment4D s2,
            double tA,
            double tB,
            double effectiveHorizM,
            double effectiveVertM,
            double rEnuM) {
        double du = tB - tA;
        double dt1 = tA - s1.tStart();
        double dt2 = tA - s2.tStart();
        double rx = (s2.x0() + s2.vx() * dt2) - (s1.x0() + s1.vx() * dt1);
        double ry = (s2.y0() + s2.vy() * dt2) - (s1.y0() + s1.vy() * dt1);
        double rz = (s2.z0() + s2.vz() * dt2) - (s1.z0() + s1.vz() * dt1);
        double vx = s2.vx() - s1.vx();
        double vy = s2.vy() - s1.vy();
        double vz = s2.vz() - s1.vz();

        double uZIn;
        double uZOut;
        if (Math.abs(vz) < 1e-9) {
            if (Math.abs(rz) >= effectiveVertM) {
                return null;
            }
            uZIn = 0.0;
            uZOut = du;
        } else {
            double tz1 = (-effectiveVertM - rz) / vz;
            double tz2 = (effectiveVertM - rz) / vz;
            uZIn = Math.max(0.0, Math.min(tz1, tz2));
            uZOut = Math.min(du, Math.max(tz1, tz2));
            if (uZIn > uZOut || (uZIn == uZOut && Math.abs(rz + vz * uZIn) >= effectiveVertM)) {
                return null;
            }
        }

        double a = vx * vx + vy * vy;
        double bHalf = rx * vx + ry * vy;
        double c = rx * rx + ry * ry - rEnuM * rEnuM;
        double uHIn;
        double uHOut;
        if (a < 1e-9) {
            if (c >= 0.0) {
                return null;
            }
            uHIn = 0.0;
            uHOut = du;
        } else {
            double disc = bHalf * bHalf - a * c;
            if (disc < 0.0) {
                return null;
            }
            double sqrtDisc = Math.sqrt(disc);
            uHIn = Math.max(0.0, (-bHalf - sqrtDisc) / a);
            uHOut = Math.min(du, (-bHalf + sqrtDisc) / a);
        }

        double uLo = Math.max(uZIn, uHIn);
        double uHi = Math.min(uZOut, uHOut);
        if (uLo > uHi) {
            return null;
        }

        double wSq = VERTICAL_DISTANCE_WEIGHT * VERTICAL_DISTANCE_WEIGHT;
        double qA = a + wSq * vz * vz;
        double qB = bHalf + wSq * rz * vz;
        double uOpt = qA > 1e-12 ? Math.max(uLo, Math.min(uHi, -qB / qA)) : uLo;

        InstantCandidate candidate = evaluateExactInstant(s1, s2, tA + uOpt, effectiveHorizM, effectiveVertM);
        if (candidate == null && uLo < uHi) {
            double eps = Math.min(1e-3, 0.5 * (uHi - uLo));
            if (uOpt <= uLo) {
                candidate = evaluateExactInstant(s1, s2, tA + uLo + eps, effectiveHorizM, effectiveVertM);
            } else if (uOpt >= uHi) {
                candidate = evaluateExactInstant(s1, s2, tA + uHi - eps, effectiveHorizM, effectiveVertM);
            }
            if (candidate == null && a >= 1e-9) {
                double uHOpt = Math.max(uLo, Math.min(uHi, -bHalf / a));
                if (uHOpt <= uLo) {
                    uHOpt = uLo + eps;
                } else if (uHOpt >= uHi) {
                    uHOpt = uHi - eps;
                }
                candidate = evaluateExactInstant(s1, s2, tA + uHOpt, effectiveHorizM, effectiveVertM);
            }
            if (candidate == null) {
                candidate = evaluateExactInstant(s1, s2, tA + 0.5 * (uLo + uHi), effectiveHorizM, effectiveVertM);
            }
        }
        return candidate;
    }

    private InstantCandidate evaluateExactInstant(
            RouteSegment4D s1,
            RouteSegment4D s2,
            double tSec,
            double effectiveHorizM,
            double effectiveVertM) {
        double dt1 = tSec - s1.tStart();
        double dt2 = tSec - s2.tStart();
        double lat1 = s1.lat0() + s1.vLat() * dt1;
        double lon1 = s1.lon0() + s1.vLon() * dt1;
        double alt1 = s1.z0() + s1.vz() * dt1;

        double lat2 = s2.lat0() + s2.vLat() * dt2;
        double lon2 = s2.lon0() + s2.vLon() * dt2;
        double alt2 = s2.z0() + s2.vz() * dt2;

        double distVert = Math.abs(alt1 - alt2);
        if (distVert >= effectiveVertM) {
            return null;
        }
        double distHoriz = haversineMeters(lat1, lon1, lat2, lon2);
        if (distHoriz >= effectiveHorizM) {
            return null;
        }
        double combined = Math.hypot(distHoriz, VERTICAL_DISTANCE_WEIGHT * distVert);
        return new InstantCandidate(
                tSec,
                distHoriz,
                distVert,
                combined,
                0.5 * (lat1 + lat2),
                0.5 * (lon1 + lon2),
                0.5 * (alt1 + alt2)
        );
    }

    private PrecomputedRoute precomputeRoute(List<Waypoint3D> points) {
        int n = points.size();
        double[] cum = new double[n];
        Waypoint3D first = points.getFirst();
        double minLat = first.lat();
        double maxLat = first.lat();
        double minLon = first.lon();
        double maxLon = first.lon();
        double minAlt = first.altitudeM();
        double maxAlt = first.altitudeM();

        for (int i = 1; i < n; i++) {
            Waypoint3D prev = points.get(i - 1);
            Waypoint3D cur = points.get(i);
            cum[i] = cum[i - 1] + haversineMeters(prev.lat(), prev.lon(), cur.lat(), cur.lon());
            if (cur.lat() < minLat) minLat = cur.lat();
            if (cur.lat() > maxLat) maxLat = cur.lat();
            if (cur.lon() < minLon) minLon = cur.lon();
            if (cur.lon() > maxLon) maxLon = cur.lon();
            if (cur.altitudeM() < minAlt) minAlt = cur.altitudeM();
            if (cur.altitudeM() > maxAlt) maxAlt = cur.altitudeM();
        }
        return new PrecomputedRoute(points, cum, cum[n - 1], minLat, maxLat, minLon, maxLon, minAlt, maxAlt);
    }

    private List<RouteSegment4D> buildSegments(
            PrecomputedRoute route,
            double startSec,
            double endSec,
            double refLat,
            double refLon,
            double metersPerLatDeg,
            double metersPerLonDeg) {
        List<Waypoint3D> points = route.points();
        double duration = endSec - startSec;
        if (points.isEmpty() || duration <= 0.0) {
            return List.of();
        }
        if (points.size() == 1) {
            Waypoint3D p = points.getFirst();
            double x = normalizeDeltaLon(p.lon() - refLon) * metersPerLonDeg;
            double y = (p.lat() - refLat) * metersPerLatDeg;
            return List.of(new RouteSegment4D(
                    startSec, endSec, x, y, p.altitudeM(), 0.0, 0.0, 0.0, p.lat(), p.lon(), 0.0, 0.0));
        }

        if (route.totalDistM() <= 0.001) {
            double totalVert = 0.0;
            for (int i = 0; i < points.size() - 1; i++) {
                totalVert += Math.abs(points.get(i + 1).altitudeM() - points.get(i).altitudeM());
            }
            if (totalVert <= 0.001) {
                Waypoint3D p = points.getFirst();
                double x = normalizeDeltaLon(p.lon() - refLon) * metersPerLonDeg;
                double y = (p.lat() - refLat) * metersPerLatDeg;
                return List.of(new RouteSegment4D(
                        startSec, endSec, x, y, p.altitudeM(), 0.0, 0.0, 0.0, p.lat(), p.lon(), 0.0, 0.0));
            }
            List<RouteSegment4D> vertSegs = new ArrayList<>(points.size() - 1);
            double accVert = 0.0;
            for (int i = 0; i < points.size() - 1; i++) {
                Waypoint3D p1 = points.get(i);
                Waypoint3D p2 = points.get(i + 1);
                double segVert = Math.abs(p2.altitudeM() - p1.altitudeM());
                if (segVert <= 1e-6) {
                    continue;
                }
                double t0 = startSec + duration * (accVert / totalVert);
                accVert += segVert;
                double t1 = startSec + duration * (accVert / totalVert);
                double dt = t1 - t0;
                if (dt <= 1e-9) {
                    continue;
                }
                double x0 = normalizeDeltaLon(p1.lon() - refLon) * metersPerLonDeg;
                double y0 = (p1.lat() - refLat) * metersPerLatDeg;
                vertSegs.add(new RouteSegment4D(
                        t0, t1, x0, y0, p1.altitudeM(),
                        0.0, 0.0, (p2.altitudeM() - p1.altitudeM()) / dt,
                        p1.lat(), p1.lon(), 0.0, 0.0));
            }
            return vertSegs;
        }

        double[] cum = route.cumulativeDistM();
        double totalDist = route.totalDistM();
        List<RouteSegment4D> segments = new ArrayList<>(points.size() - 1);
        for (int i = 0; i < points.size() - 1; i++) {
            double segLen = cum[i + 1] - cum[i];
            if (segLen <= 0.001) {
                continue;
            }
            double t0 = startSec + duration * (cum[i] / totalDist);
            double t1 = startSec + duration * (cum[i + 1] / totalDist);
            double dt = t1 - t0;
            if (dt <= 1e-9) {
                continue;
            }
            Waypoint3D p1 = points.get(i);
            Waypoint3D p2 = points.get(i + 1);
            double x0 = normalizeDeltaLon(p1.lon() - refLon) * metersPerLonDeg;
            double y0 = (p1.lat() - refLat) * metersPerLatDeg;
            double dLonStep = normalizeDeltaLon(p2.lon() - p1.lon());
            double x1 = x0 + dLonStep * metersPerLonDeg;
            double y1 = (p2.lat() - refLat) * metersPerLatDeg;
            segments.add(new RouteSegment4D(
                    t0, t1,
                    x0, y0, p1.altitudeM(),
                    (x1 - x0) / dt, (y1 - y0) / dt, (p2.altitudeM() - p1.altitudeM()) / dt,
                    p1.lat(), p1.lon(),
                    (p2.lat() - p1.lat()) / dt, dLonStep / dt));
        }
        return segments;
    }

    private static boolean routesOverlapAabb(
            PrecomputedRoute a, PrecomputedRoute b, double horizMarginM, double vertMarginM) {
        if (a.maxAlt() + vertMarginM < b.minAlt() || b.maxAlt() + vertMarginM < a.minAlt()) {
            return false;
        }
        double latPadDeg = (horizMarginM / METERS_PER_DEGREE_CONSERVATIVE) + 1e-6;
        if (a.maxLat() + latPadDeg < b.minLat() || b.maxLat() + latPadDeg < a.minLat()) {
            return false;
        }
        double maxAbsLat = Math.max(
                Math.max(Math.abs(a.minLat()), Math.abs(a.maxLat())),
                Math.max(Math.abs(b.minLat()), Math.abs(b.maxLat())));
        if (maxAbsLat >= 89.0 || Math.abs(a.minLon() - b.maxLon()) > 180.0
                || Math.abs(b.minLon() - a.maxLon()) > 180.0) {
            return true;
        }
        double lonPadDeg = (horizMarginM / (METERS_PER_DEGREE_CONSERVATIVE * Math.max(0.01, Math.cos(Math.toRadians(maxAbsLat))))) + 1e-6;
        return !(a.maxLon() + lonPadDeg < b.minLon() || b.maxLon() + lonPadDeg < a.minLon());
    }

    private static ConflictSeverity classifySeverity(
            double horizDistM, double vertDistM, SeparationThresholds thresholds) {
        if (horizDistM < thresholds.criticalHorizontalM() && vertDistM < thresholds.criticalVerticalM()) {
            return ConflictSeverity.CRITICAL;
        }
        if (horizDistM < thresholds.horizontalMinM() * 0.5 && vertDistM < thresholds.verticalMinM() * 0.6) {
            return ConflictSeverity.HIGH;
        }
        if (horizDistM < thresholds.horizontalMinM() * 0.8) {
            return ConflictSeverity.MEDIUM;
        }
        return ConflictSeverity.LOW;
    }

    private static double secondsBetween(Instant start, Instant end) {
        return Duration.between(start, end).toNanos() / 1_000_000_000.0;
    }

    private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    }

    private static double normalizeDeltaLon(double deltaLonDeg) {
        double d = deltaLonDeg;
        while (d > 180.0) {
            d -= 360.0;
        }
        while (d < -180.0) {
            d += 360.0;
        }
        return d;
    }

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
