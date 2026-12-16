package com.utm.contracts.trajectory;

import com.utm.contracts.trajectory.Trajectory4DEngine.ConflictSeverity;
import com.utm.contracts.trajectory.Trajectory4DEngine.EvaluationResult;
import com.utm.contracts.trajectory.Trajectory4DEngine.SeparationThresholds;
import com.utm.contracts.trajectory.Trajectory4DEngine.Trajectory4D;
import com.utm.contracts.trajectory.Trajectory4DEngine.TrajectoryConflict;
import com.utm.contracts.trajectory.Trajectory4DEngine.Waypoint3D;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Standards Equivalence: Trajectory4DEngine vs Brute-Force 4D Oracle")
class Trajectory4DEngineStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);
    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final double VERT_WEIGHT = 5.0;
    private static final Instant BASE_TIME = Instant.parse("2026-12-16T08:00:00Z");

    private final Trajectory4DEngine engine = new Trajectory4DEngine();

    private record Seg(
            double t0, double t1,
            double x0, double y0, double z0,
            double vx, double vy, double vz,
            double lat0, double lon0, double vLat, double vLon) {
    }

    private record Hit(double t, double dH, double dV, double metric, double midLat, double midLon, double midAlt) {
    }

    @Test
    @DisplayName("Defaults lock ASTM/sWC 15m corridor, 10m altitude buffer, and 150m/30m/50m/15m separation thresholds")
    void defaults_matchNormativeConstants() {
        Trajectory4D defaulted = new Trajectory4D(
                "fl-0", List.of(new Waypoint3D(10.77, 106.70, 60.0)), BASE_TIME, BASE_TIME.plusSeconds(60), 0.0, -5.0);
        assertThat(defaulted.corridorRadiusM()).isEqualTo(15.0);
        assertThat(defaulted.altitudeBufferM()).isEqualTo(10.0);
        assertThat(SeparationThresholds.DEFAULT.horizontalMinM()).isEqualTo(150.0);
        assertThat(SeparationThresholds.DEFAULT.verticalMinM()).isEqualTo(30.0);
        assertThat(SeparationThresholds.DEFAULT.criticalHorizontalM()).isEqualTo(50.0);
        assertThat(SeparationThresholds.DEFAULT.criticalVerticalM()).isEqualTo(15.0);
    }

    @Test
    @DisplayName("Randomized multi-leg trajectory evaluation matches independent O(S1*S2) brute-force oracle without AABB pruning")
    void evaluatePair_randomizedMultiLeg_matchesBruteForceOracle() {
        Random rng = new Random(20261216L);
        for (int i = 0; i < SAMPLES; i++) {
            double baseLat;
            double baseLon;
            double spreadDeg;
            int bucket = i % 10;
            if (bucket == 8) {
                baseLat = (rng.nextBoolean() ? 1.0 : -1.0) * (60.0 + rng.nextDouble() * 29.8);
                baseLon = -170.0 + rng.nextDouble() * 340.0;
                spreadDeg = 0.02;
            } else if (bucket == 9) {
                baseLat = -30.0 + rng.nextDouble() * 60.0;
                baseLon = rng.nextBoolean() ? 179.998 : -179.998;
                spreadDeg = 0.006;
            } else {
                baseLat = 10.77;
                baseLon = 106.70;
                spreadDeg = (bucket == 0) ? 0.05 : 0.004;
            }
            Trajectory4D candidate = randomTrajectory(rng, "cand-" + i, baseLat, baseLon, Math.min(spreadDeg, 0.004), 0, 120, 120, 600);
            int timeOffset = (i % 7 == 0) ? 900 : rng.nextInt(240) - 60;
            double peerLon = (bucket == 9 && rng.nextBoolean()) ? (baseLon > 0 ? -179.998 : 179.998) : baseLon;
            Trajectory4D other = randomTrajectory(rng, "peer-" + i, baseLat, peerLon, spreadDeg, timeOffset, 120, 120, 600);
            Optional<TrajectoryConflict> actual = engine.evaluatePair(candidate, other, SeparationThresholds.DEFAULT);
            Optional<TrajectoryConflict> expected = bruteForcePair(candidate, other, SeparationThresholds.DEFAULT);
            assertConflictEquals(i, actual, expected);
        }
    }

    @Test
    @DisplayName("Exact horizontal/vertical boundary touches, high latitudes, antimeridian, and single-waypoint hovers match oracle")
    void evaluatePair_exactBoundariesAndExtremeCoordinates_matchesBruteForceOracle() {
        double lat150m = 150.0 / (Math.toRadians(1.0) * EARTH_RADIUS_M);
        double[] deltas = { -1e-6, -1e-9, 0.0, 1e-9, 1e-6 };
        for (double d : deltas) {
            Trajectory4D a = Trajectory4D.of("a",
                    List.of(new Waypoint3D(10.77, 106.70, 50.0), new Waypoint3D(10.77, 106.71, 50.0)),
                    BASE_TIME, BASE_TIME.plusSeconds(120));
            Trajectory4D bLat = Trajectory4D.of("b-lat",
                    List.of(new Waypoint3D(10.77 + lat150m + d, 106.70, 50.0), new Waypoint3D(10.77 + lat150m + d, 106.71, 50.0)),
                    BASE_TIME, BASE_TIME.plusSeconds(120));
            assertConflictEquals(1, engine.evaluatePair(a, bLat, SeparationThresholds.DEFAULT),
                    bruteForcePair(a, bLat, SeparationThresholds.DEFAULT));

            Trajectory4D bAlt = Trajectory4D.of("b-alt",
                    List.of(new Waypoint3D(10.77, 106.70, 80.0 + d * 1000.0), new Waypoint3D(10.77, 106.71, 80.0 + d * 1000.0)),
                    BASE_TIME, BASE_TIME.plusSeconds(120));
            assertConflictEquals(2, engine.evaluatePair(a, bAlt, SeparationThresholds.DEFAULT),
                    bruteForcePair(a, bAlt, SeparationThresholds.DEFAULT));
        }

        Trajectory4D polarA = Trajectory4D.of("p-a", List.of(new Waypoint3D(89.999, 10.0, 60.0)),
                BASE_TIME, BASE_TIME.plusSeconds(60));
        Trajectory4D polarB = Trajectory4D.of("p-b", List.of(new Waypoint3D(89.999, -170.0, 60.0)),
                BASE_TIME, BASE_TIME.plusSeconds(60));
        assertConflictEquals(3, engine.evaluatePair(polarA, polarB, SeparationThresholds.DEFAULT),
                bruteForcePair(polarA, polarB, SeparationThresholds.DEFAULT));

        Trajectory4D amA = Trajectory4D.of("am-a",
                List.of(new Waypoint3D(0.0, 179.9995, 60.0), new Waypoint3D(0.0, -179.9995, 60.0)),
                BASE_TIME, BASE_TIME.plusSeconds(60));
        Trajectory4D amB = Trajectory4D.of("am-b",
                List.of(new Waypoint3D(0.0, -179.9995, 60.0), new Waypoint3D(0.0, 179.9995, 60.0)),
                BASE_TIME, BASE_TIME.plusSeconds(60));
        assertConflictEquals(4, engine.evaluatePair(amA, amB, SeparationThresholds.DEFAULT),
                bruteForcePair(amA, amB, SeparationThresholds.DEFAULT));
    }

    @Test
    @DisplayName("evaluateAgainstMany excludes self, skips invalid entries, and matches brute-force over same-hour spatially disjoint fleets")
    void evaluateAgainstMany_sameHourDisjointFleet_matchesBruteForceOracle() {
        Random rng = new Random(20261216L + 99L);
        Trajectory4D candidate = randomTrajectory(rng, "self-flight", 10.77, 106.70, 0.005, 0, 10, 600, 600);
        int fleetSize = 500;
        List<Trajectory4D> peers = new ArrayList<>(fleetSize + 3);
        peers.add(null);
        peers.add(candidate);
        peers.add(new Trajectory4D("empty", List.of(), BASE_TIME, BASE_TIME.plusSeconds(60), 15.0, 10.0));
        for (int i = 0; i < fleetSize; i++) {
            boolean near = (i % 10 == 0);
            double latShift = near ? 0.0 : 0.05 + (i % 7) * 0.03;
            double lonShift = near ? 0.0 : 0.05 + (i / 7) * 0.03;
            peers.add(randomTrajectory(rng, "peer-" + i, 10.77 + latShift, 106.70 + lonShift, 0.004, 0, 30, 500, 700));
        }
        EvaluationResult actual = engine.evaluateAgainstMany(candidate, peers, SeparationThresholds.DEFAULT);
        List<TrajectoryConflict> expectedConflicts = new ArrayList<>();
        int expectedEvaluated = 0;
        for (Trajectory4D peer : peers) {
            if (peer == null || peer.waypoints().isEmpty() || !peer.endTime().isAfter(peer.startTime())
                    || "self-flight".equals(peer.flightId())) {
                continue;
            }
            expectedEvaluated++;
            bruteForcePair(candidate, peer, SeparationThresholds.DEFAULT).ifPresent(expectedConflicts::add);
        }
        assertThat(actual.evaluatedTrajectories()).isEqualTo(expectedEvaluated);
        assertThat(actual.clear()).isEqualTo(expectedConflicts.isEmpty());
        assertThat(actual.conflicts()).hasSameSizeAs(expectedConflicts);
        for (int i = 0; i < expectedConflicts.size(); i++) {
            assertConflictEquals(i, Optional.of(actual.conflicts().get(i)), Optional.of(expectedConflicts.get(i)));
        }
    }

    @Test
    @DisplayName("Touching time boundaries and vertical-only hover trajectories produce exact oracle agreement")
    void evaluatePair_boundaryTouchesAndHover_matchesOracle() {
        Trajectory4D a = Trajectory4D.of("a",
                List.of(new Waypoint3D(10.77, 106.70, 50.0), new Waypoint3D(10.77, 106.70, 100.0)),
                BASE_TIME, BASE_TIME.plusSeconds(100));
        Trajectory4D touchEnd = Trajectory4D.of("b",
                List.of(new Waypoint3D(10.77, 106.70, 50.0), new Waypoint3D(10.77, 106.70, 100.0)),
                BASE_TIME.plusSeconds(100), BASE_TIME.plusSeconds(200));
        Trajectory4D hover = Trajectory4D.of("c",
                List.of(new Waypoint3D(10.77, 106.70, 75.0)),
                BASE_TIME.plusSeconds(20), BASE_TIME.plusSeconds(80));
        assertThat(engine.evaluatePair(a, touchEnd, SeparationThresholds.DEFAULT)).isEmpty();
        assertConflictEquals(-1, engine.evaluatePair(a, hover, SeparationThresholds.DEFAULT),
                bruteForcePair(a, hover, SeparationThresholds.DEFAULT));
    }

    private static Trajectory4D randomTrajectory(
            Random rng, String id, double baseLat, double baseLon, double spreadDeg,
            int baseStartSec, int startJitterSec, int minDurSec, int maxDurSec) {
        int count = 1 + rng.nextInt(6);
        List<Waypoint3D> wps = new ArrayList<>(count);
        double lat = clampLat(baseLat + (rng.nextDouble() - 0.5) * spreadDeg);
        double lon = wrapLon(baseLon + (rng.nextDouble() - 0.5) * spreadDeg);
        double alt = 30.0 + rng.nextDouble() * 80.0;
        wps.add(new Waypoint3D(lat, lon, alt));
        for (int i = 1; i < count; i++) {
            lat = clampLat(lat + (rng.nextDouble() - 0.5) * 0.0025);
            lon = wrapLon(lon + (rng.nextDouble() - 0.5) * 0.0025);
            alt = Math.max(10.0, Math.min(180.0, alt + (rng.nextDouble() - 0.5) * 20.0));
            wps.add(new Waypoint3D(lat, lon, alt));
        }
        int start = baseStartSec + (startJitterSec > 0 ? rng.nextInt(startJitterSec) : 0);
        int dur = minDurSec + (maxDurSec > minDurSec ? rng.nextInt(maxDurSec - minDurSec) : 0);
        double corridor = rng.nextBoolean() ? 15.0 : 20.0 + rng.nextInt(150);
        double altBuf = rng.nextBoolean() ? 10.0 : 12.0 + rng.nextInt(30);
        return new Trajectory4D(id, wps, BASE_TIME.plusSeconds(start), BASE_TIME.plusSeconds(start + dur), corridor, altBuf);
    }

    private static Optional<TrajectoryConflict> bruteForcePair(
            Trajectory4D a, Trajectory4D b, SeparationThresholds t) {
        Instant ovStart = a.startTime().isAfter(b.startTime()) ? a.startTime() : b.startTime();
        Instant ovEnd = a.endTime().isBefore(b.endTime()) ? a.endTime() : b.endTime();
        if (!ovEnd.isAfter(ovStart)) {
            return Optional.empty();
        }
        double effH = Math.max(t.horizontalMinM(), a.corridorRadiusM() + b.corridorRadiusM());
        double effV = Math.max(t.verticalMinM(), a.altitudeBufferM() + b.altitudeBufferM());
        double minLat = a.waypoints().stream().mapToDouble(Waypoint3D::lat).min().orElse(0.0);
        double maxLat = a.waypoints().stream().mapToDouble(Waypoint3D::lat).max().orElse(0.0);
        double minLon = a.waypoints().stream().mapToDouble(Waypoint3D::lon).min().orElse(0.0);
        double maxLon = a.waypoints().stream().mapToDouble(Waypoint3D::lon).max().orElse(0.0);
        double refLat = 0.5 * (minLat + maxLat);
        double refLon = 0.5 * (minLon + maxLon);
        double mLat = Math.toRadians(1.0) * EARTH_RADIUS_M;
        double mLon = mLat * Math.max(0.01, Math.cos(Math.toRadians(refLat)));

        Instant refT = a.startTime();
        List<Seg> segsA = buildSegs(a.waypoints(), 0.0, sec(refT, a.endTime()), refLat, refLon, mLat, mLon);
        List<Seg> segsB = buildSegs(b.waypoints(), sec(refT, b.startTime()), sec(refT, b.endTime()), refLat, refLon, mLat, mLon);
        double ovS = sec(refT, ovStart);
        double ovE = sec(refT, ovEnd);
        double rEnu = effH * 1.005 + 0.1;

        Hit worst = null;
        for (Seg s1 : segsA) {
            for (Seg s2 : segsB) {
                double tA = Math.max(ovS, Math.max(s1.t0(), s2.t0()));
                double tB = Math.min(ovE, Math.min(s1.t1(), s2.t1()));
                if (tB < tA) {
                    continue;
                }
                Hit hit = evalSegPair(s1, s2, tA, tB, effH, effV, rEnu);
                if (hit != null && (worst == null || hit.metric() < worst.metric())) {
                    worst = hit;
                }
            }
        }
        if (worst == null) {
            return Optional.empty();
        }
        ConflictSeverity sev = classify(worst.dH(), worst.dV(), t);
        return Optional.of(new TrajectoryConflict(
                b.flightId(),
                refT.plusNanos(Math.round(worst.t() * 1_000_000_000.0)),
                round1(worst.dH()),
                round1(worst.dV()),
                worst.midLat(),
                worst.midLon(),
                round1(worst.midAlt()),
                sev));
    }

    private static List<Seg> buildSegs(
            List<Waypoint3D> pts, double s, double e, double refLat, double refLon, double mLat, double mLon) {
        double dur = e - s;
        if (pts.size() == 1) {
            Waypoint3D p = pts.getFirst();
            return List.of(new Seg(s, e, wrapLon(p.lon() - refLon) * mLon, (p.lat() - refLat) * mLat, p.altitudeM(),
                    0, 0, 0, p.lat(), p.lon(), 0, 0));
        }
        double[] cum = new double[pts.size()];
        for (int i = 1; i < pts.size(); i++) {
            cum[i] = cum[i - 1] + haversine(pts.get(i - 1).lat(), pts.get(i - 1).lon(), pts.get(i).lat(), pts.get(i).lon());
        }
        double total = cum[pts.size() - 1];
        List<Seg> out = new ArrayList<>();
        if (total <= 0.001) {
            double totalV = 0.0;
            for (int i = 0; i < pts.size() - 1; i++) {
                totalV += Math.abs(pts.get(i + 1).altitudeM() - pts.get(i).altitudeM());
            }
            if (totalV <= 0.001) {
                Waypoint3D p = pts.getFirst();
                return List.of(new Seg(s, e, wrapLon(p.lon() - refLon) * mLon, (p.lat() - refLat) * mLat, p.altitudeM(),
                        0, 0, 0, p.lat(), p.lon(), 0, 0));
            }
            double acc = 0.0;
            for (int i = 0; i < pts.size() - 1; i++) {
                Waypoint3D p1 = pts.get(i);
                Waypoint3D p2 = pts.get(i + 1);
                double dv = Math.abs(p2.altitudeM() - p1.altitudeM());
                if (dv <= 1e-6) continue;
                double t0 = s + dur * (acc / totalV);
                acc += dv;
                double t1 = s + dur * (acc / totalV);
                double dt = t1 - t0;
                if (dt <= 1e-9) continue;
                out.add(new Seg(t0, t1, wrapLon(p1.lon() - refLon) * mLon, (p1.lat() - refLat) * mLat, p1.altitudeM(),
                        0, 0, (p2.altitudeM() - p1.altitudeM()) / dt, p1.lat(), p1.lon(), 0, 0));
            }
            return out;
        }
        for (int i = 0; i < pts.size() - 1; i++) {
            double len = cum[i + 1] - cum[i];
            if (len <= 0.001) continue;
            double t0 = s + dur * (cum[i] / total);
            double t1 = s + dur * (cum[i + 1] / total);
            double dt = t1 - t0;
            if (dt <= 1e-9) continue;
            Waypoint3D p1 = pts.get(i);
            Waypoint3D p2 = pts.get(i + 1);
            double x0 = wrapLon(p1.lon() - refLon) * mLon;
            double y0 = (p1.lat() - refLat) * mLat;
            double dLon = wrapLon(p2.lon() - p1.lon());
            double x1 = x0 + dLon * mLon;
            out.add(new Seg(t0, t1, x0, y0, p1.altitudeM(),
                    (x1 - x0) / dt, ((p2.lat() - refLat) * mLat - y0) / dt, (p2.altitudeM() - p1.altitudeM()) / dt,
                    p1.lat(), p1.lon(), (p2.lat() - p1.lat()) / dt, dLon / dt));
        }
        return out;
    }

    private static Hit evalSegPair(Seg s1, Seg s2, double tA, double tB, double effH, double effV, double rEnu) {
        double du = tB - tA;
        double rx = (s2.x0() + s2.vx() * (tA - s2.t0())) - (s1.x0() + s1.vx() * (tA - s1.t0()));
        double ry = (s2.y0() + s2.vy() * (tA - s2.t0())) - (s1.y0() + s1.vy() * (tA - s1.t0()));
        double rz = (s2.z0() + s2.vz() * (tA - s2.t0())) - (s1.z0() + s1.vz() * (tA - s1.t0()));
        double vx = s2.vx() - s1.vx();
        double vy = s2.vy() - s1.vy();
        double vz = s2.vz() - s1.vz();
        double uZ0 = 0.0, uZ1 = du;
        if (Math.abs(vz) < 1e-9) {
            if (Math.abs(rz) >= effV) return null;
        } else {
            double z1 = (-effV - rz) / vz, z2 = (effV - rz) / vz;
            uZ0 = Math.max(0.0, Math.min(z1, z2));
            uZ1 = Math.min(du, Math.max(z1, z2));
            if (uZ0 > uZ1 || (uZ0 == uZ1 && Math.abs(rz + vz * uZ0) >= effV)) return null;
        }
        double a = vx * vx + vy * vy, bH = rx * vx + ry * vy, c = rx * rx + ry * ry - rEnu * rEnu;
        double uH0 = 0.0, uH1 = du;
        if (a < 1e-9) {
            if (c >= 0.0) return null;
        } else {
            double d = bH * bH - a * c;
            if (d < 0.0) return null;
            double sd = Math.sqrt(d);
            uH0 = Math.max(0.0, (-bH - sd) / a);
            uH1 = Math.min(du, (-bH + sd) / a);
        }
        double lo = Math.max(uZ0, uH0), hi = Math.min(uZ1, uH1);
        if (lo > hi) return null;
        double w2 = VERT_WEIGHT * VERT_WEIGHT;
        double qA = a + w2 * vz * vz, qB = bH + w2 * rz * vz;
        double uOpt = qA > 1e-12 ? Math.max(lo, Math.min(hi, -qB / qA)) : lo;
        Hit h = probe(s1, s2, tA + uOpt, effH, effV);
        if (h == null && lo < hi) {
            double eps = Math.min(1e-3, 0.5 * (hi - lo));
            if (uOpt <= lo) h = probe(s1, s2, tA + lo + eps, effH, effV);
            else if (uOpt >= hi) h = probe(s1, s2, tA + hi - eps, effH, effV);
            if (h == null && a >= 1e-9) {
                double uHOpt = Math.max(lo, Math.min(hi, -bH / a));
                if (uHOpt <= lo) uHOpt = lo + eps;
                else if (uHOpt >= hi) uHOpt = hi - eps;
                h = probe(s1, s2, tA + uHOpt, effH, effV);
            }
            if (h == null) h = probe(s1, s2, tA + 0.5 * (lo + hi), effH, effV);
        }
        return h;
    }

    private static Hit probe(Seg s1, Seg s2, double t, double effH, double effV) {
        double d1 = t - s1.t0(), d2 = t - s2.t0();
        double lat1 = s1.lat0() + s1.vLat() * d1, lon1 = s1.lon0() + s1.vLon() * d1, alt1 = s1.z0() + s1.vz() * d1;
        double lat2 = s2.lat0() + s2.vLat() * d2, lon2 = s2.lon0() + s2.vLon() * d2, alt2 = s2.z0() + s2.vz() * d2;
        double dv = Math.abs(alt1 - alt2);
        if (dv >= effV) return null;
        double dh = haversine(lat1, lon1, lat2, lon2);
        if (dh >= effH) return null;
        return new Hit(t, dh, dv, Math.hypot(dh, VERT_WEIGHT * dv), 0.5 * (lat1 + lat2), 0.5 * (lon1 + lon2), 0.5 * (alt1 + alt2));
    }

    private static ConflictSeverity classify(double dh, double dv, SeparationThresholds t) {
        if (dh < t.criticalHorizontalM() && dv < t.criticalVerticalM()) return ConflictSeverity.CRITICAL;
        if (dh < t.horizontalMinM() * 0.5 && dv < t.verticalMinM() * 0.6) return ConflictSeverity.HIGH;
        if (dh < t.horizontalMinM() * 0.8) return ConflictSeverity.MEDIUM;
        return ConflictSeverity.LOW;
    }

    private static void assertConflictEquals(int idx, Optional<TrajectoryConflict> actual, Optional<TrajectoryConflict> expected) {
        assertThat(actual.isPresent()).as("case %d presence", idx).isEqualTo(expected.isPresent());
        if (actual.isPresent()) {
            TrajectoryConflict a = actual.get(), e = expected.get();
            assertThat(a.otherFlightId()).isEqualTo(e.otherFlightId());
            assertThat(a.conflictTime()).isEqualTo(e.conflictTime());
            assertThat(a.horizontalDistanceM()).isEqualTo(e.horizontalDistanceM());
            assertThat(a.verticalDistanceM()).isEqualTo(e.verticalDistanceM());
            assertThat(a.midLat()).isEqualTo(e.midLat());
            assertThat(a.midLon()).isEqualTo(e.midLon());
            assertThat(a.midAltitudeM()).isEqualTo(e.midAltitudeM());
            assertThat(a.severity()).isEqualTo(e.severity());
        }
    }

    private static double clampLat(double lat) { return Math.max(-90.0, Math.min(90.0, lat)); }

    private static double wrapLon(double lon) {
        double d = lon;
        while (d > 180.0) d -= 360.0;
        while (d < -180.0) d += 360.0;
        return d;
    }

    private static double sec(Instant a, Instant b) { return Duration.between(a, b).toNanos() / 1_000_000_000.0; }
    private static double round1(double v) { return Math.round(v * 10.0) / 10.0; }

    private static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(h), Math.sqrt(Math.max(0.0, 1.0 - h)));
    }
}
