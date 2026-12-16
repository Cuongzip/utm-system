package com.utm.contracts.trajectory;

import com.utm.contracts.trajectory.TrajectorySegmentScratch.PreparedCandidate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class Trajectory4DEngine {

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

        Instant candStart = candidate.startTime();
        Instant candEnd = candidate.endTime();
        String candId = candidate.flightId();
        double candCorridor = candidate.corridorRadiusM();
        double candAltBuf = candidate.altitudeBufferM();
        double minHoriz = effectiveThresholds.horizontalMinM();
        double minVert = effectiveThresholds.verticalMinM();

        TrajectoryAabbBounds candBounds = null;
        PreparedCandidate prepared = null;
        TrajectorySegmentScratch scratch = null;
        List<TrajectoryConflict> conflicts = null;
        int evaluated = 0;

        for (Trajectory4D other : others) {
            if (other == null || other.waypoints().isEmpty() || !other.endTime().isAfter(other.startTime())) {
                continue;
            }
            if (candId != null && candId.equals(other.flightId())) {
                continue;
            }
            evaluated++;
            Instant otherStart = other.startTime();
            Instant otherEnd = other.endTime();
            Instant overlapStart = candStart.isAfter(otherStart) ? candStart : otherStart;
            Instant overlapEnd = candEnd.isBefore(otherEnd) ? candEnd : otherEnd;
            if (!overlapEnd.isAfter(overlapStart)) {
                continue;
            }
            if (candBounds == null) {
                candBounds = TrajectoryAabbBounds.fromWaypoints(candidate.waypoints());
            }
            double effectiveHorizM = Math.max(minHoriz, candCorridor + other.corridorRadiusM());
            double effectiveVertM = Math.max(minVert, candAltBuf + other.altitudeBufferM());
            if (!candBounds.overlapsWaypoints(other.waypoints(), effectiveHorizM, effectiveVertM)) {
                continue;
            }
            if (prepared == null) {
                prepared = TrajectorySegmentScratch.prepareCandidate(candidate, candBounds);
                scratch = new TrajectorySegmentScratch();
            }
            TrajectoryConflict conflict = evaluatePreparedPair(
                    prepared, other, overlapStart, overlapEnd,
                    effectiveHorizM, effectiveVertM, effectiveThresholds, scratch);
            if (conflict != null) {
                if (conflicts == null) {
                    conflicts = new ArrayList<>();
                }
                conflicts.add(conflict);
            }
        }
        return new EvaluationResult(conflicts == null, evaluated, conflicts == null ? List.of() : conflicts);
    }

    public Optional<TrajectoryConflict> evaluatePair(
            Trajectory4D candidate,
            Trajectory4D other,
            SeparationThresholds thresholds) {
        Objects.requireNonNull(candidate, "candidate must not be null");
        Objects.requireNonNull(other, "other must not be null");
        SeparationThresholds effectiveThresholds = thresholds != null ? thresholds : SeparationThresholds.DEFAULT;
        if (candidate.waypoints().isEmpty() || other.waypoints().isEmpty()
                || !candidate.endTime().isAfter(candidate.startTime())
                || !other.endTime().isAfter(other.startTime())) {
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

        TrajectoryAabbBounds candBounds = TrajectoryAabbBounds.fromWaypoints(candidate.waypoints());
        if (!candBounds.overlapsWaypoints(other.waypoints(), effectiveHorizM, effectiveVertM)) {
            return Optional.empty();
        }

        PreparedCandidate prepared = TrajectorySegmentScratch.prepareCandidate(candidate, candBounds);
        return Optional.ofNullable(evaluatePreparedPair(
                prepared, other, overlapStart, overlapEnd,
                effectiveHorizM, effectiveVertM, effectiveThresholds, new TrajectorySegmentScratch()));
    }

    private TrajectoryConflict evaluatePreparedPair(
            PreparedCandidate prepared,
            Trajectory4D other,
            Instant overlapStart,
            Instant overlapEnd,
            double effectiveHorizM,
            double effectiveVertM,
            SeparationThresholds thresholds,
            TrajectorySegmentScratch scratch) {
        Instant refTime = prepared.refTime();
        double otherStartSec = TrajectorySegmentScratch.secondsBetween(refTime, other.startTime());
        double otherEndSec = TrajectorySegmentScratch.secondsBetween(refTime, other.endTime());
        double ovStartSec = TrajectorySegmentScratch.secondsBetween(refTime, overlapStart);
        double ovEndSec = TrajectorySegmentScratch.secondsBetween(refTime, overlapEnd);

        List<Waypoint3D> otherPts = other.waypoints();
        double[] cumB = scratch.ensureCum(otherPts.size());
        double totalDistB = TrajectorySegmentScratch.fillCumulativeDistances(otherPts, cumB);
        double[] segsB = scratch.ensureSegs(Math.max(1, otherPts.size() - 1));
        int segCountB = TrajectorySegmentScratch.buildSegments(
                otherPts, cumB, totalDistB, otherStartSec, otherEndSec,
                prepared.refLat(), prepared.refLon(),
                prepared.metersPerLatDeg(), prepared.metersPerLonDeg(), segsB);

        scratch.resetWorst();
        findWorstSegmentPairConflict(
                prepared.segs(), prepared.segCount(), segsB, segCountB,
                ovStartSec, ovEndSec, effectiveHorizM, effectiveVertM, scratch);
        if (!scratch.hasWorst) {
            return null;
        }

        Instant conflictTime = refTime.plusNanos(Math.round(scratch.worstTime * 1_000_000_000.0));
        return new TrajectoryConflict(
                other.flightId(),
                conflictTime,
                round1(scratch.worstHoriz),
                round1(scratch.worstVert),
                scratch.worstMidLat,
                scratch.worstMidLon,
                round1(scratch.worstMidAlt),
                classifySeverity(scratch.worstHoriz, scratch.worstVert, thresholds));
    }

    private void findWorstSegmentPairConflict(
            double[] segsA, int n1, double[] segsB, int n2,
            double ovStartSec, double ovEndSec, double effectiveHorizM, double effectiveVertM,
            TrajectorySegmentScratch scratch) {
        int i = 0;
        int j = 0;
        double rEnuM = effectiveHorizM * 1.005 + 0.1;
        while (i < n1 && j < n2) {
            int o1 = i * TrajectorySegmentScratch.STRIDE;
            int o2 = j * TrajectorySegmentScratch.STRIDE;
            double s1End = segsA[o1 + TrajectorySegmentScratch.T_END];
            double s2End = segsB[o2 + TrajectorySegmentScratch.T_END];
            double tA = Math.max(ovStartSec, Math.max(
                    segsA[o1 + TrajectorySegmentScratch.T_START], segsB[o2 + TrajectorySegmentScratch.T_START]));
            double tB = Math.min(ovEndSec, Math.min(s1End, s2End));
            if (tB >= tA) {
                evaluateOverlappingSegments(
                        segsA, o1, segsB, o2, tA, tB, effectiveHorizM, effectiveVertM, rEnuM, scratch);
            }
            if (s1End <= s2End) {
                i++;
            } else {
                j++;
            }
        }
    }

    private void evaluateOverlappingSegments(
            double[] segsA, int o1, double[] segsB, int o2, double tA, double tB,
            double effectiveHorizM, double effectiveVertM, double rEnuM, TrajectorySegmentScratch scratch) {
        double du = tB - tA;
        double dt1 = tA - segsA[o1 + TrajectorySegmentScratch.T_START];
        double dt2 = tA - segsB[o2 + TrajectorySegmentScratch.T_START];
        double rx = (segsB[o2 + TrajectorySegmentScratch.X0] + segsB[o2 + TrajectorySegmentScratch.VX] * dt2)
                - (segsA[o1 + TrajectorySegmentScratch.X0] + segsA[o1 + TrajectorySegmentScratch.VX] * dt1);
        double ry = (segsB[o2 + TrajectorySegmentScratch.Y0] + segsB[o2 + TrajectorySegmentScratch.VY] * dt2)
                - (segsA[o1 + TrajectorySegmentScratch.Y0] + segsA[o1 + TrajectorySegmentScratch.VY] * dt1);
        double rz = (segsB[o2 + TrajectorySegmentScratch.Z0] + segsB[o2 + TrajectorySegmentScratch.VZ] * dt2)
                - (segsA[o1 + TrajectorySegmentScratch.Z0] + segsA[o1 + TrajectorySegmentScratch.VZ] * dt1);
        double vx = segsB[o2 + TrajectorySegmentScratch.VX] - segsA[o1 + TrajectorySegmentScratch.VX];
        double vy = segsB[o2 + TrajectorySegmentScratch.VY] - segsA[o1 + TrajectorySegmentScratch.VY];
        double vz = segsB[o2 + TrajectorySegmentScratch.VZ] - segsA[o1 + TrajectorySegmentScratch.VZ];

        double uZIn;
        double uZOut;
        if (Math.abs(vz) < 1e-9) {
            if (Math.abs(rz) >= effectiveVertM) {
                return;
            }
            uZIn = 0.0;
            uZOut = du;
        } else {
            double tz1 = (-effectiveVertM - rz) / vz;
            double tz2 = (effectiveVertM - rz) / vz;
            uZIn = Math.max(0.0, Math.min(tz1, tz2));
            uZOut = Math.min(du, Math.max(tz1, tz2));
            if (uZIn > uZOut || (uZIn == uZOut && Math.abs(rz + vz * uZIn) >= effectiveVertM)) {
                return;
            }
        }

        double a = vx * vx + vy * vy;
        double bHalf = rx * vx + ry * vy;
        double c = rx * rx + ry * ry - rEnuM * rEnuM;
        double uHIn;
        double uHOut;
        if (a < 1e-9) {
            if (c >= 0.0) {
                return;
            }
            uHIn = 0.0;
            uHOut = du;
        } else {
            double disc = bHalf * bHalf - a * c;
            if (disc < 0.0) {
                return;
            }
            double sqrtDisc = Math.sqrt(disc);
            uHIn = Math.max(0.0, (-bHalf - sqrtDisc) / a);
            uHOut = Math.min(du, (-bHalf + sqrtDisc) / a);
        }

        double uLo = Math.max(uZIn, uHIn);
        double uHi = Math.min(uZOut, uHOut);
        if (uLo > uHi) {
            return;
        }

        double wSq = VERTICAL_DISTANCE_WEIGHT * VERTICAL_DISTANCE_WEIGHT;
        double qA = a + wSq * vz * vz;
        double qB = bHalf + wSq * rz * vz;
        double uOpt = qA > 1e-12 ? Math.max(uLo, Math.min(uHi, -qB / qA)) : uLo;

        boolean hit = probeExactInstant(segsA, o1, segsB, o2, tA + uOpt, effectiveHorizM, effectiveVertM, scratch);
        if (!hit && uLo < uHi) {
            double eps = Math.min(1e-3, 0.5 * (uHi - uLo));
            if (uOpt <= uLo) {
                hit = probeExactInstant(segsA, o1, segsB, o2, tA + uLo + eps, effectiveHorizM, effectiveVertM, scratch);
            } else if (uOpt >= uHi) {
                hit = probeExactInstant(segsA, o1, segsB, o2, tA + uHi - eps, effectiveHorizM, effectiveVertM, scratch);
            }
            if (!hit && a >= 1e-9) {
                double uHOpt = Math.max(uLo, Math.min(uHi, -bHalf / a));
                if (uHOpt <= uLo) {
                    uHOpt = uLo + eps;
                } else if (uHOpt >= uHi) {
                    uHOpt = uHi - eps;
                }
                hit = probeExactInstant(segsA, o1, segsB, o2, tA + uHOpt, effectiveHorizM, effectiveVertM, scratch);
            }
            if (!hit) {
                probeExactInstant(segsA, o1, segsB, o2, tA + 0.5 * (uLo + uHi), effectiveHorizM, effectiveVertM, scratch);
            }
        }
    }

    private boolean probeExactInstant(
            double[] segsA, int o1, double[] segsB, int o2, double tSec,
            double effectiveHorizM, double effectiveVertM, TrajectorySegmentScratch scratch) {
        double dt1 = tSec - segsA[o1 + TrajectorySegmentScratch.T_START];
        double dt2 = tSec - segsB[o2 + TrajectorySegmentScratch.T_START];
        double alt1 = segsA[o1 + TrajectorySegmentScratch.Z0] + segsA[o1 + TrajectorySegmentScratch.VZ] * dt1;
        double alt2 = segsB[o2 + TrajectorySegmentScratch.Z0] + segsB[o2 + TrajectorySegmentScratch.VZ] * dt2;
        double distVert = Math.abs(alt1 - alt2);
        if (distVert >= effectiveVertM) {
            return false;
        }
        double lat1 = segsA[o1 + TrajectorySegmentScratch.LAT0] + segsA[o1 + TrajectorySegmentScratch.VLAT] * dt1;
        double lon1 = segsA[o1 + TrajectorySegmentScratch.LON0] + segsA[o1 + TrajectorySegmentScratch.VLON] * dt1;
        double lat2 = segsB[o2 + TrajectorySegmentScratch.LAT0] + segsB[o2 + TrajectorySegmentScratch.VLAT] * dt2;
        double lon2 = segsB[o2 + TrajectorySegmentScratch.LON0] + segsB[o2 + TrajectorySegmentScratch.VLON] * dt2;
        double distHoriz = TrajectorySegmentScratch.haversineMeters(lat1, lon1, lat2, lon2);
        if (distHoriz >= effectiveHorizM) {
            return false;
        }
        double combined = Math.hypot(distHoriz, VERTICAL_DISTANCE_WEIGHT * distVert);
        if (!scratch.hasWorst || combined < scratch.worstMetric) {
            scratch.hasWorst = true;
            scratch.worstTime = tSec;
            scratch.worstHoriz = distHoriz;
            scratch.worstVert = distVert;
            scratch.worstMetric = combined;
            scratch.worstMidLat = 0.5 * (lat1 + lat2);
            scratch.worstMidLon = 0.5 * (lon1 + lon2);
            scratch.worstMidAlt = 0.5 * (alt1 + alt2);
        }
        return true;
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

    private static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
