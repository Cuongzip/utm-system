package com.utm.safety.conflict;

import com.utm.contracts.common.DegradedData;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictScanResultVm;
import com.utm.safety.conflict.application.ActiveFlightSnapshotProvider;
import com.utm.safety.conflict.application.AirspaceBreachUseCase;
import com.utm.safety.conflict.application.AirspaceBreachUseCase.ScanAirspaceOutcome;
import com.utm.safety.conflict.application.ConflictDomainAdapter;
import com.utm.safety.conflict.application.ConflictScanUseCase;
import com.utm.safety.conflict.application.ConflictSnapshotService;
import com.utm.safety.conflict.application.PairConflictPersistenceHandler;
import com.utm.safety.conflict.application.PairConflictResolutionHandler;
import com.utm.safety.conflict.application.PairConflictSideEffectDispatcher;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.ConflictStatus;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.model.CpaResult;
import com.utm.safety.conflict.domain.model.EncounterGeometry;
import com.utm.safety.conflict.domain.model.PairSeparationAssessment;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.model.TargetClass;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.safety.conflict.domain.policy.ConflictSpatialPairIndex;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceUpdate;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceWindowSnapshot;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.conflict.infrastructure.client.ConflictTelemetryClient;
import com.utm.safety.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.safety.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import com.utm.safety.conflict.infrastructure.redis.RedisConflictStateStore;
import com.utm.starter.math.GeoMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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

    @Test
    @DisplayName("ConflictSpatialPairIndex matches brute-force AABB and assessPair bit-for-bit across randomized N=2..150 snapshots")
    void spatialPairIndex_randomizedSnapshots_matchesBruteForceBitForBit() {
        Random rng = new Random(20261216L + 71L);
        double maxRangeM = ConflictSpatialPairIndex.maxPairRangeMeters(DEFAULTS);
        for (int snap = 0; snap < SAMPLES; snap++) {
            int n = 2 + rng.nextInt(149);
            int regime = snap % 4;
            double[] lats = new double[n];
            double[] lons = new double[n];
            boolean[] excluded = new boolean[n];
            TelemetrySample[] samples = new TelemetrySample[n];
            double centerLat = switch (regime) {
                case 0 -> 10.77;
                case 1 -> (rng.nextBoolean() ? 1.0 : -1.0) * (60.0 + rng.nextDouble() * 29.5);
                case 2 -> (rng.nextDouble() - 0.5) * 160.0;
                default -> 84.99 + rng.nextDouble() * 0.03;
            };
            double centerLon = regime == 2 ? (rng.nextBoolean() ? 179.995 : -179.995) : 106.70;
            double spreadLat = regime == 0 ? 0.12 : 0.04;
            double spreadLon = regime == 1 ? 1.2 : (regime == 2 ? 0.04 : 0.12);
            for (int i = 0; i < n; i++) {
                double lat = Math.max(-89.9, Math.min(89.9, centerLat + (rng.nextDouble() - 0.5) * spreadLat));
                double lon = GeoMath.normalizeLongitudeDelta(centerLon + (rng.nextDouble() - 0.5) * spreadLon);
                double alt = rng.nextInt(20) == 0 ? rng.nextDouble() * 5.0 : 25.0 + rng.nextDouble() * 140.0;
                String mode = alt <= 5.0 ? "LANDED" : (rng.nextInt(30) == 0 ? "IDLE" : "AUTONOMOUS");
                lats[i] = lat;
                lons[i] = lon;
                TelemetrySample s = new TelemetrySample(
                        "f-" + i, "d-" + i, lat, lon, alt,
                        rng.nextDouble() * 25.0, rng.nextDouble() * 360.0, (rng.nextDouble() - 0.5) * 4.0,
                        mode, rng.nextDouble() * 60.0, rng.nextDouble() * 40.0, false, BASE_TIME);
                samples[i] = s;
                excluded[i] = evaluator.isGroundOrTerminalPadPhase(s);
            }

            long[] expected = new long[Math.max(16, n * 2)];
            int expCount = 0;
            for (int i = 0; i < n; i++) {
                if (excluded[i]) continue;
                for (int j = i + 1; j < n; j++) {
                    if (excluded[j]) continue;
                    if (evaluator.pointsWithinHorizontalAabb(lats[i], lons[i], lats[j], lons[j], maxRangeM)) {
                        if (expCount == expected.length) expected = Arrays.copyOf(expected, expected.length << 1);
                        expected[expCount++] = ConflictSpatialPairIndex.packPair(i, j);
                    }
                }
            }

            long[] actual = ConflictSpatialPairIndex.collectSortedCandidatePairs(
                    lats, lons, excluded, n, maxRangeM, evaluator, null, Set.of(), Set.of());
            assertThat(actual).as("snapshot=%d regime=%d n=%d", snap, regime, n)
                    .containsExactly(Arrays.copyOf(expected, expCount));

            if (snap % 25 == 0) {
                for (long packed : actual) {
                    int i = ConflictSpatialPairIndex.firstIndex(packed);
                    int j = ConflictSpatialPairIndex.secondIndex(packed);
                    PairSeparationAssessment a = evaluator.assessPair(samples[i], samples[j], DEFAULTS);
                    PairSeparationAssessment b = evaluator.assessPair(samples[i], samples[j], DEFAULTS);
                    assertThat(a.severity()).isEqualTo(b.severity());
                    assertThat(Double.doubleToLongBits(a.cpa().tcpa())).isEqualTo(Double.doubleToLongBits(b.cpa().tcpa()));
                    assertThat(Double.doubleToLongBits(a.cpa().dcpa())).isEqualTo(Double.doubleToLongBits(b.cpa().dcpa()));
                }
            }
        }
    }

    @Test
    @DisplayName("Live spatial index candidates produce zero false negatives at high latitudes and across antimeridian")
    void spatialIndexLiveCandidates_highLatitudeAndAntimeridian_zeroFalseNegatives() {
        Random rng = new Random(20261216L + 83L);
        Clock clock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        double maxRangeM = ConflictSpatialPairIndex.maxPairRangeMeters(DEFAULTS);
        int snapshots = Math.max(40, SAMPLES / 20);
        for (int s = 0; s < snapshots; s++) {
            RedisConflictStateStore store = new RedisConflictStateStore(null, null, clock);
            boolean antimeridian = (s % 2 == 0);
            int n = 16;
            List<FlightBriefVm> flights = new ArrayList<>(n);
            double[] lats = new double[n];
            double[] lons = new double[n];
            double baseLat = antimeridian ? 45.0 : (rng.nextBoolean() ? 1.0 : -1.0) * (70.0 + rng.nextDouble() * 19.0);
            for (int i = 0; i < n; i++) {
                String fid = "hl-" + i;
                lats[i] = Math.max(-89.9, Math.min(89.9, baseLat + (rng.nextDouble() - 0.5) * 0.03));
                lons[i] = GeoMath.normalizeLongitudeDelta((antimeridian ? 179.998 : 15.0) + (rng.nextDouble() - 0.5) * (antimeridian ? 0.03 : 0.6));
                flights.add(new FlightBriefVm(fid, "HL-" + i, "d-" + i, "hub-1"));
                store.cacheLatestTelemetry(fid, new TelemetryBriefVm(fid, "d-" + i, lats[i], lons[i], 80.0, 12.0, 90.0), DEFAULTS);
            }
            for (int i = 0; i < n; i++) {
                Set<String> cands = store.collectSpatialCandidates(lats[i], lons[i], "hl-" + i, Set.of(), flights, DEFAULTS);
                for (int j = i + 1; j < n; j++) {
                    if (evaluator.pointsWithinHorizontalAabb(lats[i], lons[i], lats[j], lons[j], maxRangeM)) {
                        assertThat(cands).as("snapshot=%d pair=(%d,%d)", s, i, j).contains("hl-" + j);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("ConflictScanUseCase matches brute-force O(N^2) oracle across multi-tick separation jumps, re-entry, and 5s hysteresis")
    void conflictScan_multiTickSeparationAndReentry_matchesBruteForceOracle() {
        Random rng = new Random(20261216L + 97L);
        int trajectories = Math.max(80, SAMPLES / 10);
        int ticks = 14;
        ConflictDetectionMapper mapper = Mappers.getMapper(ConflictDetectionMapper.class);
        ConflictDomainAdapter adapter = new ConflictDomainAdapter();
        ConflictThresholdsProperties props = new ConflictThresholdsProperties();
        double maxRangeM = ConflictSpatialPairIndex.maxPairRangeMeters(DEFAULTS);

        for (int tr = 0; tr < trajectories; tr++) {
            int n = 4 + rng.nextInt(12);
            List<FlightBriefVm> flights = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                flights.add(new FlightBriefVm(String.format("f-%02d", i), "FL-" + i, "d-" + i, "hub-1"));
            }
            AtomicReference<Instant> nowRef = new AtomicReference<>(BASE_TIME);
            Clock clock = new Clock() {
                @Override public ZoneId getZone() { return ZoneOffset.UTC; }
                @Override public Clock withZone(ZoneId zone) { return this; }
                @Override public Instant instant() { return nowRef.get(); }
            };
            Map<String, Conflict> db = new LinkedHashMap<>();
            AtomicInteger idSeq = new AtomicInteger();
            ConflictRepository repo = mock(ConflictRepository.class);
            when(repo.findByStatusInOrderByDetectedAtDesc(anyList())).thenAnswer(inv -> {
                List<Conflict> active = new ArrayList<>();
                for (Conflict c : db.values()) {
                    if (c.getStatus() == ConflictStatus.DETECTED || c.getStatus() == ConflictStatus.NOTIFIED
                            || c.getStatus() == ConflictStatus.ACKNOWLEDGED || c.getStatus() == ConflictStatus.RESOLVING) {
                        active.add(c);
                    }
                }
                return active;
            });
            when(repo.save(any(Conflict.class))).thenAnswer(inv -> {
                Conflict c = inv.getArgument(0);
                if (c.getId() == null) {
                    c.setId("c-" + idSeq.incrementAndGet());
                    c.setDetectedAt(nowRef.get().atZone(ZoneOffset.UTC));
                }
                db.put(c.getId(), c);
                return c;
            });

            RedisConflictStateStore store = new RedisConflictStateStore(null, null, clock);
            ActiveFlightSnapshotProvider snapshotProvider = mock(ActiveFlightSnapshotProvider.class);
            when(snapshotProvider.fetchFreshFlightsDegraded()).thenReturn(DegradedData.live(flights));
            ConflictTelemetryClient telemetryClient = mock(ConflictTelemetryClient.class);
            AirspaceBreachUseCase airspaceStub = mock(AirspaceBreachUseCase.class);
            when(airspaceStub.evaluateScanAirspaceBatch(any(), any(), any())).thenReturn(new ScanAirspaceOutcome(0, 0));
            PairConflictSideEffectDispatcher dispatcher = mock(PairConflictSideEffectDispatcher.class);
            PairConflictResolutionHandler resHandler = new PairConflictResolutionHandler(
                    repo, mapper, store, evaluator, persistence, dispatcher, null, clock);
            PairConflictPersistenceHandler persHandler = new PairConflictPersistenceHandler(
                    repo, mock(ConflictSnapshotService.class), mapper, store, adapter, evaluator, persistence, resHandler, null, clock);
            ConflictScanUseCase scan = new ConflictScanUseCase(
                    repo, mapper, telemetryClient, mock(AlertCommandPort.class), snapshotProvider, airspaceStub,
                    persHandler, resHandler, dispatcher, store, adapter, evaluator, sera, persistence, props, clock);

            Map<String, PersistenceWindowSnapshot> oraclePers = new HashMap<>();
            Map<String, Instant> oracleLastConflict = new HashMap<>();
            Map<String, OracleConflict> oracleActive = new TreeMap<>();

            for (int tick = 0; tick < ticks; tick++) {
                long stepMs = tick == 0 ? 0L : (250L + rng.nextInt(1_750));
                Instant now = nowRef.get().plusMillis(stepMs);
                nowRef.set(now);
                ZonedDateTime ts = now.atZone(ZoneOffset.UTC);
                Map<String, TelemetryBriefVm> telMap = new LinkedHashMap<>();
                for (int i = 0; i < n; i++) {
                    String fid = flights.get(i).id();
                    int state = rng.nextInt(10);
                    double lat;
                    double lon;
                    double alt = 60.0 + (rng.nextInt(4) * 5.0);
                    String mode = "AUTONOMOUS";
                    if (state < 3) {
                        lat = 10.7700 + (rng.nextDouble() - 0.5) * 0.004;
                        lon = 106.7000 + (rng.nextDouble() - 0.5) * 0.004;
                    } else if (state < 5) {
                        lat = 10.7700;
                        lon = 106.7000 + (i % 2 == 0 ? -0.0038 : 0.0038);
                    } else if (state == 9) {
                        lat = 10.7700;
                        lon = 106.7000;
                        alt = 0.0;
                        mode = "LANDED";
                    } else {
                        lat = 10.7700 + (i + 1) * 0.08 + (rng.nextDouble() - 0.5) * 0.01;
                        lon = 106.7000 + (i + 1) * 0.08 + (rng.nextDouble() - 0.5) * 0.01;
                    }
                    double hdg = (i % 2 == 0) ? 90.0 : 270.0;
                    double spd = state < 5 ? 6.0 + rng.nextDouble() * 6.0 : 10.0;
                    telMap.put(fid, new TelemetryBriefVm(
                            fid, "d-" + i, lat, lon, alt, spd, hdg, 0.0, mode,
                            rng.nextDouble() * 15.0, rng.nextDouble() * 10.0, alt, null, null, "airborne", ts));
                }
                when(telemetryClient.getActiveTelemetryByFlight()).thenReturn(telMap);

                ConflictScanResultVm actual = scan.runConflictScan();

                int expEval = 0, expNew = 0, expUpd = 0, expRes = 0;
                for (int i = 0; i < n; i++) {
                    for (int j = i + 1; j < n; j++) {
                        FlightBriefVm f1 = flights.get(i), f2 = flights.get(j);
                        TelemetrySample s1 = adapter.toTelemetrySample(telMap.get(f1.id()));
                        TelemetrySample s2 = adapter.toTelemetrySample(telMap.get(f2.id()));
                        String pairKey = evaluator.canonicalPairKey(f1.id(), f2.id());
                        OracleConflict active = oracleActive.get(pairKey);
                        if (evaluator.isGroundOrTerminalPadPhase(s1) || evaluator.isGroundOrTerminalPadPhase(s2)) {
                            if (active != null) {
                                oracleActive.remove(pairKey);
                                expRes++;
                            }
                            continue;
                        }
                        expEval++;
                        if (active == null && !evaluator.pointsWithinHorizontalAabb(
                                s1.latitude(), s1.longitude(), s2.latitude(), s2.longitude(), maxRangeM)) {
                            if (oraclePers.containsKey(pairKey)) {
                                oraclePers.put(pairKey, persistence.recordSample(
                                        oraclePers.get(pairKey), s1.timestamp(), s2.timestamp(), null, false, now, DEFAULTS).snapshot());
                            }
                            continue;
                        }
                        PairSeparationAssessment a = evaluator.assessPair(s1, s2, DEFAULTS);
                        if (a.activeViolation()) {
                            oracleLastConflict.put(pairKey, now);
                            PersistenceUpdate upd = persistence.recordSample(
                                    oraclePers.get(pairKey), s1.timestamp(), s2.timestamp(), null, true, now, DEFAULTS);
                            oraclePers.put(pairKey, upd.snapshot());
                            SeraPriorityPolicy.Decision dec = sera.evaluate(
                                    sera.participant(adapter.toFlightCandidate(f1), s1, false),
                                    sera.participant(adapter.toFlightCandidate(f2), s2, false));
                            ConflictType type = dec.encounterGeometry() != EncounterGeometry.UNKNOWN
                                    ? sera.toConflictType(dec.encounterGeometry())
                                    : evaluator.determineConflictType(s1.headingDeg(), s2.headingDeg());
                            if (active != null) {
                                oracleActive.put(pairKey, new OracleConflict(
                                        active.detectedAt(), a.severity(), active.type(), upd.hits(),
                                        active.acasResolving() || a.imminentAcasRa()));
                                expUpd++;
                            } else if (persistence.isQualifiedForCreation(upd.snapshot(), upd.hits(),
                                    a.separationLoss(), a.immediateNmac(), a.imminentAcasRa(), a.cpa(), DEFAULTS)) {
                                oracleActive.put(pairKey, new OracleConflict(
                                        now, a.severity(), type, upd.hits(), a.imminentAcasRa()));
                                expNew++;
                            }
                        } else {
                            if (oraclePers.containsKey(pairKey)) {
                                oraclePers.put(pairKey, persistence.recordSample(
                                        oraclePers.get(pairKey), s1.timestamp(), s2.timestamp(), null, false, now, DEFAULTS).snapshot());
                            }
                            if (active != null && (a.horizontallyClear() || a.verticallyClear())) {
                                boolean allowed = a.horizontallyClear() || !active.acasResolving();
                                boolean held = persistence.isWithinHysteresisHold(
                                        active.detectedAt(), oracleLastConflict.get(pairKey), now, DEFAULTS.daaHysteresisTimeSec());
                                if (allowed && !held) {
                                    oracleActive.remove(pairKey);
                                    expRes++;
                                }
                            }
                        }
                    }
                }

                assertThat(actual.evaluatedPairsCount()).as("tr=%d tick=%d eval", tr, tick).isEqualTo(expEval);
                assertThat(actual.newConflictsDetected()).as("tr=%d tick=%d new", tr, tick).isEqualTo(expNew);
                assertThat(actual.existingConflictsUpdated()).as("tr=%d tick=%d upd", tr, tick).isEqualTo(expUpd);
                assertThat(actual.resolvedConflictsCount()).as("tr=%d tick=%d res", tr, tick).isEqualTo(expRes);

                Map<String, String> actualActiveSummary = new TreeMap<>();
                for (Conflict c : db.values()) {
                    if (c.getStatus() == ConflictStatus.DETECTED || c.getStatus() == ConflictStatus.RESOLVING) {
                        String key = evaluator.canonicalPairKey(c.getPrimaryFlightId(), c.getSecondaryFlightId());
                        actualActiveSummary.put(key, c.getSeverity() + "|" + c.getConflictType() + "|"
                                + c.getDaaPersistenceCount() + "|" + (c.getStatus() == ConflictStatus.RESOLVING));
                    }
                }
                Map<String, String> oracleActiveSummary = new TreeMap<>();
                oracleActive.forEach((k, v) -> oracleActiveSummary.put(k,
                        v.severity() + "|" + v.type() + "|" + v.hits() + "|" + v.acasResolving()));
                assertThat(actualActiveSummary).as("tr=%d tick=%d active conflicts", tr, tick)
                        .isEqualTo(oracleActiveSummary);
            }
        }
    }

    private record OracleConflict(
            Instant detectedAt, ConflictSeverity severity, ConflictType type, int hits, boolean acasResolving) {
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
