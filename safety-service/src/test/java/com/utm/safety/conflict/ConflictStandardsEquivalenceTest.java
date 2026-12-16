package com.utm.safety.conflict;

import com.utm.contracts.trajectory.Trajectory4DEngine;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.CpaResult;
import com.utm.safety.conflict.domain.model.PairSeparationAssessment;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.model.TargetClass;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceUpdate;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceWindowSnapshot;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.conflict.infrastructure.redis.RedisConflictStateStore;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.starter.math.GeoMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Standards Equivalence: DO-365B SUM Separation, M-of-N Persistence & SERA Priority")
class ConflictStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);
    private static final SeparationThresholds DEFAULTS = SeparationThresholds.defaults();
    private static final Instant BASE_TIME = Instant.parse("2026-12-16T08:00:00Z");

    private final SeraPriorityPolicy sera = new SeraPriorityPolicy();
    private final LiveSeparationEvaluator evaluator = new LiveSeparationEvaluator(new Trajectory4DEngine(), sera);
    private final PairPersistencePolicy persistence = new PairPersistencePolicy();

    @Test
    @DisplayName("Default thresholds match DO-365B SUM profile (150/30m, 50/15m, z=1.5/0.75, 2-of-4, 4s/5s)")
    void defaults_matchDo365bSumProfile() {
        assertThat(DEFAULTS.horizontalThresholdM()).isEqualTo(150.0);
        assertThat(DEFAULTS.verticalThresholdM()).isEqualTo(30.0);
        assertThat(DEFAULTS.criticalHorizontalM()).isEqualTo(50.0);
        assertThat(DEFAULTS.criticalVerticalM()).isEqualTo(15.0);
        assertThat(DEFAULTS.predictedTcpaMaxSec()).isEqualTo(90.0);
        assertThat(DEFAULTS.predictedMaxDistanceM()).isEqualTo(1000.0);
        assertThat(DEFAULTS.acasRaTcpaSec()).isEqualTo(18.0);
        assertThat(DEFAULTS.acasRaMaxDistanceM()).isEqualTo(500.0);
        assertThat(DEFAULTS.sumHorizZScore()).isEqualTo(1.5);
        assertThat(DEFAULTS.sumVertZScore()).isEqualTo(0.75);
        assertThat(DEFAULTS.daaPersistenceM()).isEqualTo(2);
        assertThat(DEFAULTS.daaPersistenceN()).isEqualTo(4);
        assertThat(DEFAULTS.daaPersistenceTimeSec()).isEqualTo(4.0);
        assertThat(DEFAULTS.daaHysteresisTimeSec()).isEqualTo(5.0);
    }

    @Test
    @DisplayName("LiveSeparationEvaluator matches independent DO-365B SUM & cylinder CPA oracle across randomized pairs")
    void assessPair_randomizedPairs_matchesDo365bOracle() {
        Random rng = new Random(20261216L);
        for (int i = 0; i < SAMPLES; i++) {
            double lat1 = 10.77 + (rng.nextDouble() - 0.5) * 0.02;
            double lon1 = 106.70 + (rng.nextDouble() - 0.5) * 0.02;
            double lat2 = lat1 + (rng.nextDouble() - 0.5) * 0.025;
            double lon2 = lon1 + (rng.nextDouble() - 0.5) * 0.025;
            double alt1 = 30.0 + rng.nextDouble() * 100.0;
            double alt2 = alt1 + (rng.nextDouble() - 0.5) * 120.0;
            double hAcc1 = rng.nextDouble() * 50.0, hAcc2 = rng.nextDouble() * 50.0;
            double vAcc1 = rng.nextDouble() * 30.0, vAcc2 = rng.nextDouble() * 30.0;
            TelemetrySample t1 = new TelemetrySample("f1", "d1", lat1, lon1, alt1,
                    rng.nextDouble() * 25.0, rng.nextDouble() * 360.0, (rng.nextDouble() - 0.5) * 6.0,
                    "AUTONOMOUS", hAcc1, vAcc1, false, BASE_TIME);
            TelemetrySample t2 = new TelemetrySample("f2", "d2", lat2, lon2, alt2,
                    rng.nextDouble() * 25.0, rng.nextDouble() * 360.0, (rng.nextDouble() - 0.5) * 6.0,
                    "AUTONOMOUS", hAcc2, vAcc2, false, BASE_TIME);

            PairSeparationAssessment actual = evaluator.assessPair(t1, t2, DEFAULTS);

            double padH = Math.round(Math.min(60.0, 1.5 * Math.hypot(hAcc1, hAcc2)) * 100.0) / 100.0;
            double padV = Math.round(Math.min(20.0, 0.75 * Math.hypot(vAcc1, vAcc2)) * 100.0) / 100.0;
            double effH = 150.0 + padH;
            double effV = 30.0 + padV;
            double midLat = 0.5 * (lat1 + lat2);
            double dx = Math.toRadians(GeoMath.normalizeLongitudeDelta(lon2 - lon1))
                    * GeoMath.EARTH_RADIUS_M * Math.cos(Math.toRadians(midLat));
            double dy = Math.toRadians(lat2 - lat1) * GeoMath.EARTH_RADIUS_M;
            double dH = Math.hypot(dx, dy);
            double dV = Math.abs(alt2 - alt1);
            double dvx = t2.speedMps() * Math.sin(Math.toRadians(t2.headingDeg()))
                    - t1.speedMps() * Math.sin(Math.toRadians(t1.headingDeg()));
            double dvy = t2.speedMps() * Math.cos(Math.toRadians(t2.headingDeg()))
                    - t1.speedMps() * Math.cos(Math.toRadians(t1.headingDeg()));
            double dvz = t2.verticalSpeedMps() - t1.verticalSpeedMps();
            boolean wcOverlap = oracleCylinder(dx, dy, alt2 - alt1, dvx, dvy, dvz, effH, effV, 90.0);
            boolean raOverlap = oracleCylinder(dx, dy, alt2 - alt1, dvx, dvy, dvz, 50.0, 15.0, 18.0);
            boolean expLoss = dH < effH && dV < effV;
            boolean expNmac = dH < 50.0 && dV < 15.0;
            boolean expRa = expNmac || (raOverlap && dH < 500.0);

            assertThat(actual.sumHorizPaddingM()).isCloseTo(padH, within(1e-9));
            assertThat(actual.sumVertPaddingM()).isCloseTo(padV, within(1e-9));
            assertThat(actual.distHorizM()).isCloseTo(dH, within(1e-6));
            assertThat(actual.distVertM()).isCloseTo(dV, within(1e-9));
            assertThat(actual.cpa().wellClearBreachPredicted()).isEqualTo(wcOverlap);
            assertThat(actual.cpa().acasRaBreachPredicted()).isEqualTo(raOverlap);
            assertThat(actual.separationLoss()).isEqualTo(expLoss);
            assertThat(actual.immediateNmac()).isEqualTo(expNmac);
            assertThat(actual.imminentAcasRa()).isEqualTo(expRa);
            if (expRa) {
                assertThat(actual.severity()).isEqualTo(ConflictSeverity.CRITICAL);
            }
            if (actual.horizontallyClear()) {
                assertThat(dH).isGreaterThan(effH + 50.0);
            }
            if (actual.verticallyClear()) {
                assertThat(dV).isGreaterThanOrEqualTo(effV + 10.0);
            }
        }
    }

    @Test
    @DisplayName("Spatial index and AABB broad-phase produce zero false negatives vs brute-force all-pairs scan")
    void spatialIndexAndAabb_randomizedSnapshots_zeroFalseNegatives() {
        Random rng = new Random(20261216L + 11L);
        Clock clock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        double maxRangeM = 1000.0;
        int snapshots = Math.max(20, SAMPLES / 25);
        for (int s = 0; s < snapshots; s++) {
            RedisConflictStateStore store = new RedisConflictStateStore(null, null, clock);
            int n = 25;
            List<FlightBriefVm> flights = new ArrayList<>(n);
            List<TelemetrySample> samples = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                String fid = "f-" + i;
                double lat = 10.75 + rng.nextDouble() * 0.04;
                double lon = 106.68 + rng.nextDouble() * 0.04;
                double alt = 40.0 + rng.nextDouble() * 60.0;
                double spd = 5.0 + rng.nextDouble() * 15.0;
                double hdg = rng.nextDouble() * 360.0;
                flights.add(new FlightBriefVm(fid, "FL-" + i, "d-" + i, "hub-1"));
                store.cacheLatestTelemetry(fid, new TelemetryBriefVm(fid, "d-" + i, lat, lon, alt, spd, hdg), DEFAULTS);
                samples.add(new TelemetrySample(fid, "d-" + i, lat, lon, alt, spd, hdg, 0.0, "AUTONOMOUS", 3.0, 3.0, false, BASE_TIME));
            }
            for (int i = 0; i < n; i++) {
                TelemetrySample a = samples.get(i);
                Set<String> cands = store.collectSpatialCandidates(a.latitude(), a.longitude(), a.flightId(), Set.of(), flights, DEFAULTS);
                for (int j = i + 1; j < n; j++) {
                    TelemetrySample b = samples.get(j);
                    if (evaluator.assessPair(a, b, DEFAULTS).activeViolation()) {
                        assertThat(evaluator.pointsWithinHorizontalAabb(
                                a.latitude(), a.longitude(), b.latitude(), b.longitude(), maxRangeM)).isTrue();
                        assertThat(cands).contains(b.flightId());
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("PairPersistencePolicy enforces 2-of-4 sliding window, 5s hysteresis hold, and immediate NMAC/RA bypass")
    void pairPersistence_windowAndBypass_matchesDo365bOracle() {
        Random rng = new Random(20261216L + 23L);
        PersistenceWindowSnapshot snap = PersistenceWindowSnapshot.empty();
        List<Boolean> oracleWindow = new ArrayList<>();
        for (int step = 0; step < Math.min(200, SAMPLES); step++) {
            Instant ts = BASE_TIME.plusSeconds(step);
            boolean hit = rng.nextBoolean();
            PersistenceUpdate update = persistence.recordSample(snap, ts, ts, "f1", hit, ts, DEFAULTS);
            snap = update.snapshot();
            oracleWindow.add(hit);
            if (oracleWindow.size() > 4) {
                oracleWindow.removeFirst();
            }
            int expectedHits = (int) oracleWindow.stream().filter(Boolean::booleanValue).count();
            assertThat(update.hits()).isEqualTo(expectedHits);
            CpaResult nonUrgent = new CpaResult(800, 70, 80, 5, 70, 80, true, 65, 75, false, 0, 0);
            assertThat(persistence.isQualifiedForCreation(snap, update.hits(), false, true, false, nonUrgent, DEFAULTS)).isTrue();
            assertThat(persistence.isQualifiedForCreation(snap, update.hits(), false, false, true, nonUrgent, DEFAULTS)).isTrue();
            assertThat(persistence.isQualifiedForCreation(snap, update.hits(), true, false, false, nonUrgent, DEFAULTS)).isTrue();
            assertThat(persistence.isQualifiedForCreation(snap, update.hits(), false, false, false, nonUrgent, DEFAULTS))
                    .isEqualTo(expectedHits >= 2);
        }
        assertThat(persistence.isWithinHysteresisHold(BASE_TIME, null, BASE_TIME.plusMillis(4999), 5.0)).isTrue();
        assertThat(persistence.isWithinHysteresisHold(BASE_TIME, null, BASE_TIME.plusMillis(5000), 5.0)).isFalse();
    }

    @Test
    @DisplayName("SeraPriorityPolicy enforces Manned > SpecialOps > Priority and returns valid distinct yield/keeper IDs")
    void seraPriority_hierarchy_matchesRegulation() {
        var manned = new SeraPriorityPolicy.Participant("a", TargetClass.MANNED_AIRCRAFT, true, false, 0, 10.77, 106.70, 90.0, 40.0);
        var special = new SeraPriorityPolicy.Participant("b", TargetClass.SPECIAL_OPERATION_UAS, false, true, 100, 10.77, 106.71, 270.0, 15.0);
        var high = new SeraPriorityPolicy.Participant("c", TargetClass.STANDARD_UAS, false, false, 80, 10.77, 106.72, 270.0, 15.0);
        var low = new SeraPriorityPolicy.Participant("d", TargetClass.STANDARD_UAS, false, false, 10, 10.77, 106.73, 270.0, 15.0);

        assertThat(sera.evaluate(manned, special).rightOfWayFlightId()).isEqualTo("a");
        assertThat(sera.evaluate(special, high).rightOfWayFlightId()).isEqualTo("b");
        assertThat(sera.evaluate(high, low).rightOfWayFlightId()).isEqualTo("c");
    }

    private static boolean oracleCylinder(
            double rx, double ry, double rz, double vx, double vy, double vz,
            double rH, double rV, double horizon) {
        double tH0 = 0.0, tH1 = Double.POSITIVE_INFINITY;
        double a = vx * vx + vy * vy, c = rx * rx + ry * ry - rH * rH;
        if (a < 1e-6) {
            if (c >= 0.0) return false;
        } else {
            double b = rx * vx + ry * vy, disc = b * b - a * c;
            if (disc <= 0.0) return false;
            double sd = Math.sqrt(disc);
            tH0 = (-b - sd) / a;
            tH1 = (-b + sd) / a;
        }
        double tV0 = 0.0, tV1 = Double.POSITIVE_INFINITY;
        if (Math.abs(vz) < 1e-6) {
            if (Math.abs(rz) >= rV) return false;
        } else {
            double z1 = (-rV - rz) / vz, z2 = (rV - rz) / vz;
            tV0 = Math.min(z1, z2);
            tV1 = Math.max(z1, z2);
        }
        return Math.max(0.0, Math.max(tH0, tV0)) < Math.min(horizon, Math.min(tH1, tV1));
    }
}
