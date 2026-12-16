package com.utm.safety.foresight;

import com.utm.safety.foresight.domain.CandidateDeltaEvaluator;
import com.utm.safety.foresight.domain.DynamicUncertaintyModel;
import com.utm.safety.foresight.domain.LocalAStarPathfinder;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.CompiledSnapshot;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.LocalPathCheckResult;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.LocalViolation;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.PathPoint3D;
import com.utm.safety.foresight.domain.SeraRightOfWayEvaluator;
import com.utm.safety.foresight.domain.SeraRightOfWayEvaluator.Decision;
import com.utm.safety.foresight.domain.SeraRightOfWayEvaluator.EncounterGeometry;
import com.utm.safety.foresight.domain.SeraRightOfWayEvaluator.Participant;
import com.utm.safety.foresight.domain.Trajectory4DProjector;
import com.utm.safety.foresight.domain.Trajectory4DProjector.AutoResolveProjection;
import com.utm.safety.foresight.domain.model.BaselineTrajectoryCache;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.CandidateDeltaResult;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ConflictSummary;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.TrajectoryProjectionResult;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.WindObservation;
import com.utm.starter.math.GeoMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Standards Equivalence: SERA.3210, Local ED-269 Airspace, Projection Reuse & LocalAStarPathfinder")
class ForesightStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);
    private static final double METERS_PER_DEG_LAT = GeoMath.EARTH_RADIUS_M * Math.PI / 180.0;
    private static final long NOW_MS = 1_797_408_000_000L;

    @Test
    @DisplayName("SERA.3210 evaluator enforces priority hierarchy, overtaking <70 deg cone, head-on, and right-hand priority")
    void seraRightOfWay_randomizedEncounters_matchesNormativeOracle() {
        Participant slowNorth = new Participant("a", false, false, 0, 10.775, 106.700, 0.0, 10.0);
        Participant fastBehind = new Participant("b", false, false, 0, 10.770, 106.700, 10.0, 18.0);
        Decision overtake = SeraRightOfWayEvaluator.evaluate(slowNorth, fastBehind);
        assertThat(overtake.encounterGeometry()).isEqualTo(EncounterGeometry.OVERTAKING);
        assertThat(overtake.giveWayObjectId()).isEqualTo("b");
        assertThat(overtake.rightOfWayObjectId()).isEqualTo("a");

        Participant east = new Participant("a", false, false, 0, 10.770, 106.695, 90.0, 15.0);
        Participant west = new Participant("b", false, false, 0, 10.770, 106.705, 270.0, 15.0);
        Decision headOn = SeraRightOfWayEvaluator.evaluate(east, west);
        assertThat(headOn.encounterGeometry()).isEqualTo(EncounterGeometry.HEAD_ON);
        assertThat(headOn.bothMustAlterRight()).isTrue();

        Participant goingNorth = new Participant("a", false, false, 0, 10.770, 106.700, 0.0, 15.0);
        Participant fromRight = new Participant("b", false, false, 0, 10.772, 106.703, 270.0, 15.0);
        Decision converging = SeraRightOfWayEvaluator.evaluate(goingNorth, fromRight);
        assertThat(converging.encounterGeometry()).isEqualTo(EncounterGeometry.CONVERGING);
        assertThat(converging.giveWayObjectId()).isEqualTo("a");
        assertThat(converging.rightOfWayObjectId()).isEqualTo("b");

        Random rng = new Random(20261216L);
        for (int i = 0; i < SAMPLES; i++) {
            Participant a = new Participant("u-a", rng.nextInt(5) == 0, rng.nextInt(5) == 0,
                    rng.nextInt(4) * 20, 10.77 + (rng.nextDouble() - 0.5) * 0.02,
                    106.70 + (rng.nextDouble() - 0.5) * 0.02, rng.nextDouble() * 360.0, 5.0 + rng.nextDouble() * 20.0);
            Participant b = new Participant("u-b", rng.nextInt(5) == 0, rng.nextInt(5) == 0,
                    rng.nextInt(4) * 20, 10.77 + (rng.nextDouble() - 0.5) * 0.02,
                    106.70 + (rng.nextDouble() - 0.5) * 0.02, rng.nextDouble() * 360.0, 5.0 + rng.nextDouble() * 20.0);
            Decision ab = SeraRightOfWayEvaluator.evaluate(a, b);
            Decision ba = SeraRightOfWayEvaluator.evaluate(b, a);
            assertThat(ab.giveWayObjectId()).isNotEqualTo(ab.rightOfWayObjectId());
            assertThat(ab.giveWayObjectId()).isEqualTo(ba.giveWayObjectId());
            assertThat(ab.rightOfWayObjectId()).isEqualTo(ba.rightOfWayObjectId());
            if (a.manned() != b.manned()) {
                assertThat(ab.rightOfWayObjectId()).isEqualTo(a.manned() ? "u-a" : "u-b");
            } else if (a.specialOperation() != b.specialOperation()) {
                assertThat(ab.rightOfWayObjectId()).isEqualTo(a.specialOperation() ? "u-a" : "u-b");
            } else if (a.priority() != b.priority()) {
                assertThat(ab.rightOfWayObjectId()).isEqualTo(a.priority() > b.priority() ? "u-a" : "u-b");
            }
        }
    }

    @Test
    @DisplayName("LocalAStarPathfinder yields bit-identical smoothed waypoints across repeated runs and matches cold instance")
    void localAStarPathfinder_fixedSeeds_isBitIdenticalAndCapped() {
        LocalAStarPathfinder warm = new LocalAStarPathfinder();
        Random rng = new Random(20261216L + 5L);
        List<RestrictedZone> zones = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            double cLat = 10.772 + (i % 4) * 0.004;
            double cLon = 106.702 + (i / 4) * 0.004;
            double h = 0.0009;
            zones.add(new RestrictedZone("nfz-" + i, "NO_FLY_ZONE", 0.0, 200.0, "ACTIVE", List.of(
                    rectRing(cLat - h, cLat + h, cLon - h, cLon + h))));
        }
        zones.add(new RestrictedZone("nfz-holed", "NO_FLY_ZONE", 20.0, 140.0, "ACTIVE", List.of(
                rectRing(10.774, 10.782, 106.704, 106.712),
                rectRing(10.7765, 10.7795, 106.7065, 106.7095))));

        int runs = 40;
        for (int i = 0; i < runs; i++) {
            if (i == 20) {
                zones.removeLast();
                zones.add(new RestrictedZone("nfz-mutated", "RESTRICTED", 0.0, 180.0, "ACTIVE", List.of(
                        rectRing(10.775, 10.778, 106.705, 106.708))));
            }
            double sLat = 10.768 + rng.nextDouble() * 0.002;
            double sLon = 106.698 + rng.nextDouble() * 0.002;
            double gLat = 10.786 + rng.nextDouble() * 0.002;
            double gLon = 106.714 + rng.nextDouble() * 0.002;
            double alt = i % 3 == 0 ? 15.0 : 60.0;
            GeoPoint cpa = new GeoPoint(0.5 * (sLat + gLat), 0.5 * (sLon + gLon));

            LocalAStarPathfinder.PathResult first = warm.findBypassPath(sLat, sLon, gLat, gLon, alt, cpa, 300.0, zones);
            LocalAStarPathfinder.PathResult second = warm.findBypassPath(sLat, sLon, gLat, gLon, alt, cpa, 300.0, zones);
            LocalAStarPathfinder.PathResult cold = new LocalAStarPathfinder()
                    .findBypassPath(sLat, sLon, gLat, gLon, alt, cpa, 300.0, zones);
            assertThat(second).isEqualTo(first);
            assertThat(first).as("warm vs cold mismatch at run %d", i).isEqualTo(cold);
            if (first.found()) {
                assertThat(first.waypoints()).isNotEmpty();
                assertThat(first.addedPathKm()).isGreaterThanOrEqualTo(0.0);
                for (GeoPoint wp : first.waypoints()) {
                    assertThat(Double.isFinite(wp.lat()) && Double.isFinite(wp.lon())).isTrue();
                }
            } else {
                assertThat(first.waypoints()).isEmpty();
            }
        }
        RestrictedZone singleNfz = new RestrictedZone("nfz-single", "no_fly_zone", 0.0, 150.0, "active", List.of(
                rectRing(10.7685, 10.7715, 106.7080, 106.7120)));
        LocalAStarPathfinder.PathResult simple = warm.findBypassPath(
                10.7700, 106.7000, 10.7700, 106.7200, 80.0, new GeoPoint(10.7700, 106.7060), 250.0, List.of(singleNfz));
        assertThat(simple.found()).isTrue();
        assertThat(simple.waypoints()).hasSizeBetween(1, 3);
    }

    @Test
    @DisplayName("Local ED-269 evaluator matches independent analytical oracle across 5,000 randomized 3D paths")
    void localEd269Evaluator_5000RandomizedPaths_matchesIndependentOracle() {
        List<OracleZoneSpec> specs = buildEd269OracleSpecs();
        List<RestrictedZone> zones = specs.stream().map(OracleZoneSpec::zone).toList();
        LocalEd269AirspaceEvaluator evaluator = new LocalEd269AirspaceEvaluator();
        CompiledSnapshot snapshot = evaluator.compile(zones);
        assertThat(snapshot.hasUnflattenedGeometry()).isFalse();

        ZonedDateTime[] evalTimes = {
                ZonedDateTime.parse("2026-12-14T03:00:00Z"),
                ZonedDateTime.parse("2026-12-14T15:00:00Z"),
                ZonedDateTime.parse("2026-12-15T23:30:00Z"),
                ZonedDateTime.parse("2026-12-16T02:30:00Z"),
                ZonedDateTime.parse("2026-12-16T08:00:00Z"),
                ZonedDateTime.parse("2026-12-19T10:00:00Z")
        };

        Random rng = new Random(20261216L + 31L);
        int totalPaths = Math.max(5_000, SAMPLES);
        for (int i = 0; i < totalPaths; i++) {
            int ptCount = i % 20 == 0 ? 1 : 2 + rng.nextInt(5);
            List<PathPoint3D> path = new ArrayList<>(ptCount);
            for (int p = 0; p < ptCount; p++) {
                double lat = 10.725 + rng.nextDouble() * 0.080;
                double lon = 106.655 + rng.nextDouble() * 0.080;
                double alt = (p == 0 || p == ptCount - 1) && rng.nextInt(5) == 0
                        ? rng.nextDouble() * 1.9
                        : rng.nextDouble() * 210.0;
                path.add(new PathPoint3D(lat, lon, alt));
            }
            ZonedDateTime when = evalTimes[rng.nextInt(evalTimes.length)];

            LocalPathCheckResult full = evaluator.evaluatePath(snapshot, path, null, null, when, false);
            LocalPathCheckResult fast = evaluator.evaluatePath(snapshot, path, null, null, when, true);
            Set<String> expected = evaluateOracle(specs, path, when);
            boolean expectedSafe = expected.isEmpty();

            Set<String> actual = new LinkedHashSet<>();
            for (LocalViolation v : full.violations()) {
                actual.add(v.segmentIndex() + "|" + v.zoneId() + "|" + v.zoneType() + "|"
                        + v.restriction() + "|" + v.verticalReference() + "|" + v.severity());
            }
            assertThat(actual).as("ED-269 violation mismatch on path %d at %s: %s", i, when, path).isEqualTo(expected);
            assertThat(full.safe()).as("ED-269 safe mismatch on path %d", i).isEqualTo(expectedSafe);
            assertThat(fast.safe()).as("stopAtFirstBlocking mismatch on path %d", i).isEqualTo(expectedSafe);
        }
    }

    @Test
    @DisplayName("Projection reuse and streaming projector match full reference trajectory cache and candidate delta")
    void projectionReuseAndStreaming_randomizedEncounters_matchReference() {
        DynamicUncertaintyModel model = DynamicUncertaintyModel.defaultModel();
        Trajectory4DProjector projector = new Trajectory4DProjector(model, null);
        CandidateDeltaEvaluator evaluator = new CandidateDeltaEvaluator(model, projector);
        List<WindObservation> winds = List.of(
                new WindObservation("VVTS", 10.818, 106.652, 4.5, 6.0),
                new WindObservation("VVDN", 10.730, 106.710, 2.0, null));
        int[] horizons = {245, 275, 300, 600};
        Random rng = new Random(20261216L + 97L);

        for (int trial = 0; trial < 120; trial++) {
            int n = 10 + rng.nextInt(25);
            int horizon = horizons[trial % horizons.length];
            List<AgentState> states = buildMixedAgents(n, rng);

            TrajectoryProjectionResult streaming = projector.project(states, horizon, 10, false, true, true, winds, NOW_MS);
            TrajectoryProjectionResult framed = projector.project(states, horizon, 10, true, true, true, winds, NOW_MS);
            AutoResolveProjection autoProj = projector.projectForAutoResolve(states, horizon, 10, true, winds, NOW_MS);

            assertConflictListsEqual(streaming.conflicts(), framed.conflicts(), trial);
            assertConflictListsEqual(autoProj.result().conflicts(), framed.conflicts(), trial);

            BaselineTrajectoryCache ref = evaluator.buildBaselineTrajectoryCache(states, horizon, 5, winds);
            BaselineTrajectoryCache reused = evaluator.buildBaselineFromProjection(states, horizon, 5, winds, autoProj.kinematics());
            assertThat(reused.n).isEqualTo(ref.n);
            assertThat(reused.steps).isEqualTo(ref.steps);
            for (int idx = 0; idx < ref.xs.length; idx++) {
                assertThat(reused.xs[idx]).as("xs[%d] trial %d", idx, trial).isCloseTo(ref.xs[idx], within(1e-8));
                assertThat(reused.ys[idx]).as("ys[%d] trial %d", idx, trial).isCloseTo(ref.ys[idx], within(1e-8));
                assertThat(reused.zs[idx]).as("zs[%d] trial %d", idx, trial).isCloseTo(ref.zs[idx], within(1e-8));
                assertThat(reused.terminal[idx]).as("terminal[%d] trial %d", idx, trial).isEqualTo(ref.terminal[idx]);
            }

            int target = rng.nextInt(n);
            int partner = (target + 1) % n;
            ForesightAgent orig = states.get(target).object();
            AgentState candidate = new AgentState(
                    new ForesightAgent(orig.id(), orig.kind(), orig.label(),
                            orig.lat(), orig.lon(), orig.altitudeM() + 25.0,
                            (orig.headingDeg() + 20.0) % 360.0, Math.max(4.0, orig.speedMps() - 2.0), 0.0),
                    orig.altitudeM() + 25.0, 0, (orig.headingDeg() + 20.0) % 360.0, orig.speedMps(),
                    states.get(target).remainingWaypoints());
            CandidateDeltaResult dRef = evaluator.evaluateCandidateDelta(ref, target, candidate, horizon, target, partner, 120.0, 30.0);
            CandidateDeltaResult dReused = evaluator.evaluateCandidateDelta(reused, target, candidate, horizon, target, partner, 120.0, 30.0);
            assertThat(dReused.clearedPrimary()).isEqualTo(dRef.clearedPrimary());
            assertThat(dReused.secondaryConflictCount()).isEqualTo(dRef.secondaryConflictCount());
            assertThat(dReused.minPairHorizSepM()).isCloseTo(dRef.minPairHorizSepM(), within(1e-6));

            ref.updateAgent(target, candidate);
            reused.updateAgent(target, candidate);
            int probe = (target + 2) % n;
            CandidateDeltaResult dRefAfter = evaluator.evaluateCandidateDelta(ref, probe, states.get(probe), horizon, probe, target, 120.0, 30.0);
            CandidateDeltaResult dReusedAfter = evaluator.evaluateCandidateDelta(reused, probe, states.get(probe), horizon, probe, target, 120.0, 30.0);
            assertThat(dReusedAfter.clearedPrimary()).isEqualTo(dRefAfter.clearedPrimary());
            assertThat(dReusedAfter.secondaryConflictCount()).isEqualTo(dRefAfter.secondaryConflictCount());
        }
    }

    private static void assertConflictListsEqual(List<ConflictSummary> actual, List<ConflictSummary> expected, int trial) {
        assertThat(actual).as("conflict count trial %d", trial).hasSameSizeAs(expected);
        for (int i = 0; i < expected.size(); i++) {
            ConflictSummary a = actual.get(i);
            ConflictSummary e = expected.get(i);
            assertThat(a.id()).isEqualTo(e.id());
            assertThat(a.timeToConflictSec()).isEqualTo(e.timeToConflictSec());
            assertThat(a.minSeparationM()).isEqualTo(e.minSeparationM());
            assertThat(a.altitudeM()).isEqualTo(e.altitudeM());
            assertThat(a.autoResolveInSec()).isEqualTo(e.autoResolveInSec());
        }
    }

    private static List<AgentState> buildMixedAgents(int n, Random rng) {
        List<AgentState> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            boolean manned = i % 11 == 0;
            double lat = 10.75 + rng.nextDouble() * 0.04;
            double lon = 106.68 + rng.nextDouble() * 0.04;
            double alt = 40.0 + rng.nextDouble() * 80.0;
            double hdg = rng.nextDouble() * 360.0;
            double spd = manned ? 35.0 : 8.0 + rng.nextDouble() * 12.0;
            ForesightAgent obj = new ForesightAgent("ag-" + i, manned ? "manned" : "uav", "AG-" + i,
                    lat, lon, alt, hdg, spd, 0.0);
            int mode = i % 5;
            Double targetAlt = mode == 1 ? alt + 30.0 : alt;
            int holdSec = mode == 2 ? 15 : 0;
            int pendingDelay = mode == 3 ? 25 : 0;
            Double pendingAlt = mode == 3 ? alt + 20.0 : null;
            int speedSec = mode == 4 ? 30 : 0;
            List<GeoPoint> wps = mode == 0
                    ? List.of()
                    : List.of(
                    new GeoPoint(lat + Math.cos(Math.toRadians(hdg)) * 0.008, lon + Math.sin(Math.toRadians(hdg)) * 0.008),
                    new GeoPoint(lat + Math.cos(Math.toRadians(hdg + 65.0)) * 0.025, lon + Math.sin(Math.toRadians(hdg + 65.0)) * 0.025));
            list.add(new AgentState(obj, targetAlt, holdSec, hdg, spd, wps,
                    null, 85.0, null, null, pendingDelay, pendingAlt, speedSec, null, false, "active"));
        }
        return list;
    }

    private record Box(double minLat, double maxLat, double minLon, double maxLon) {
        boolean contains(double lat, double lon) {
            return lat >= minLat && lat <= maxLat && lon >= minLon && lon <= maxLon;
        }
    }

    private record Span(double s, double e) {
    }

    private record OracleZoneSpec(
            RestrictedZone zone,
            boolean activeStatus,
            String normType,
            String restriction,
            String verticalRef,
            Double floor,
            Double ceiling,
            boolean hubZone,
            boolean hubCorridor,
            Predicate<ZonedDateTime> effective,
            ShapeOracle shape) {
    }

    private interface ShapeOracle {
        boolean contains(double lat, double lon);
        List<Span> clip(double lat1, double lon1, double lat2, double lon2, double tMin, double tMax);
    }

    private static List<OracleZoneSpec> buildEd269OracleSpecs() {
        ZoneId hcm = ZoneId.of("Asia/Ho_Chi_Minh");
        ZonedDateTime tfrStart = ZonedDateTime.parse("2026-12-16T00:00:00Z");
        ZonedDateTime tfrEnd = ZonedDateTime.parse("2026-12-16T12:00:00Z");

        Box bSmall = new Box(10.735, 10.742, 106.665, 106.672);
        Box bOuter = new Box(10.745, 10.770, 106.675, 106.700);
        Box bHole = new Box(10.752, 10.763, 106.682, 106.693);
        Box bAuth = new Box(10.760, 10.785, 106.660, 106.680);
        Box bCond = new Box(10.775, 10.790, 106.695, 106.715);
        Box bRuleProhib = new Box(10.730, 10.745, 106.705, 106.720);
        Box bRuleAuth = new Box(10.748, 10.758, 106.710, 106.725);
        Box bCorridor = new Box(10.762, 10.780, 106.702, 106.728);
        Box bHub = new Box(10.766, 10.774, 106.708, 106.718);
        Box bInactive = new Box(10.730, 10.795, 106.660, 106.730);
        Box bTfr = new Box(10.782, 10.798, 106.668, 106.688);
        Box bDay = new Box(10.732, 10.744, 106.684, 106.696);
        Box bNight = new Box(10.784, 10.798, 106.714, 106.728);
        Box bDisabled = new Box(10.730, 10.795, 106.660, 106.730);
        double dCLat = 10.755, dCLon = 106.668, dRad = 0.006;

        return List.of(
                new OracleZoneSpec(
                        new RestrictedZone("z-small", "NO_FLY_ZONE", 40.0, 120.0, "ACTIVE", List.of(rectRing(bSmall))),
                        true, "no_fly_zone", "prohibited", "AGL", 40.0, 120.0, false, false, t -> true, boxShape(bSmall)),
                new OracleZoneSpec(
                        new RestrictedZone("z-holed", "prohibited", 0.0, 150.0, "active",
                                List.of(rectRing(bOuter), rectRing(bHole)), null, null, "MSL", null, null, null, null),
                        true, "prohibited", "prohibited", "AMSL", 0.0, 150.0, false, false, t -> true, holedBoxShape(bOuter, bHole)),
                new OracleZoneSpec(
                        new RestrictedZone("z-auth", "RESTRICTED", 20.0, 180.0, "active", List.of(rectRing(bAuth)),
                                "REQ_AUTHORISATION", null, "AMSL", null, null, null, null),
                        true, "restricted", "req_authorisation", "AMSL", 20.0, 180.0, false, false, t -> true, boxShape(bAuth)),
                new OracleZoneSpec(
                        new RestrictedZone("z-cond", "custom", null, 110.0, "active", List.of(rectRing(bCond)),
                                "CONDITIONAL", null, null, null, null, null, null),
                        true, "custom", "conditional", "AGL", null, 110.0, false, false, t -> true, boxShape(bCond)),
                new OracleZoneSpec(
                        new RestrictedZone("z-rule-p", "advisory", 10.0, 160.0, "active", List.of(rectRing(bRuleProhib)),
                                "NO_RESTRICTION", null, null, null, null,
                                Map.of("prohibited", true, "minAltitude", 50.0, "maxAltitude", 100.0), null),
                        true, "advisory", "prohibited", "AGL", 50.0, 100.0, false, false, t -> true, boxShape(bRuleProhib)),
                new OracleZoneSpec(
                        new RestrictedZone("z-rule-a", "advisory", 0.0, 130.0, "active", List.of(rectRing(bRuleAuth)),
                                null, null, null, null, null, Map.of("authorizationRequired", "true"), null),
                        true, "advisory", "req_authorisation", "AGL", 0.0, 130.0, false, false, t -> true, boxShape(bRuleAuth)),
                new OracleZoneSpec(
                        new RestrictedZone("z-corr", "corridor", 40.0, 120.0, "active", List.of(rectRing(bCorridor))),
                        true, "hub_corridor", "no_restriction", "AGL", 40.0, 120.0, false, true, t -> true, boxShape(bCorridor)),
                new OracleZoneSpec(
                        new RestrictedZone("z-hub", "HUB_ZONE", 0.0, 120.0, "active", List.of(rectRing(bHub))),
                        true, "hub_zone", "no_restriction", "AGL", 0.0, 120.0, true, false, t -> true, boxShape(bHub)),
                new OracleZoneSpec(
                        new RestrictedZone("z-inactive", "NO_FLY_ZONE", 0.0, 200.0, "inactive", List.of(rectRing(bInactive))),
                        false, "no_fly_zone", "prohibited", "AGL", 0.0, 200.0, false, false, t -> false, boxShape(bInactive)),
                new OracleZoneSpec(
                        new RestrictedZone("z-tfr", "TEMPORARY_RESTRICTION", 0.0, 190.0, "active", List.of(rectRing(bTfr)),
                                null, null, null, tfrStart, tfrEnd, null, null),
                        true, "temporary_restriction", "req_authorisation", "AGL", 0.0, 190.0, false, false,
                        t -> !t.isBefore(tfrStart) && !t.isAfter(tfrEnd), boxShape(bTfr)),
                new OracleZoneSpec(
                        new RestrictedZone("z-day", "NO_FLY_ZONE", 0.0, 140.0, "active", List.of(rectRing(bDay)),
                                null, null, null, null, null, null,
                                Map.of("daysOfWeek", List.of("MON", "WED"), "startTime", "06:00", "endTime", "18:00",
                                        "timezone", "Asia/Ho_Chi_Minh")),
                        true, "no_fly_zone", "prohibited", "AGL", 0.0, 140.0, false, false,
                        t -> {
                            ZonedDateTime z = t.withZoneSameInstant(hcm);
                            DayOfWeek d = z.getDayOfWeek();
                            LocalTime lt = z.toLocalTime();
                            return (d == DayOfWeek.MONDAY || d == DayOfWeek.WEDNESDAY)
                                    && !lt.isBefore(LocalTime.of(6, 0)) && !lt.isAfter(LocalTime.of(18, 0));
                        }, boxShape(bDay)),
                new OracleZoneSpec(
                        new RestrictedZone("z-night", "NO_FLY_ZONE", 0.0, 140.0, "active", List.of(rectRing(bNight)),
                                null, null, null, null, null, null,
                                Map.of("days", List.of(2), "startTime", "22:00", "endTime", "04:00", "timezone", "UTC")),
                        true, "no_fly_zone", "prohibited", "AGL", 0.0, 140.0, false, false,
                        t -> {
                            ZonedDateTime z = t.withZoneSameInstant(ZoneOffset.UTC);
                            DayOfWeek d = z.getDayOfWeek();
                            LocalTime lt = z.toLocalTime();
                            if (!lt.isBefore(LocalTime.of(22, 0))) return d == DayOfWeek.TUESDAY;
                            if (!lt.isAfter(LocalTime.of(4, 0))) return d.minus(1) == DayOfWeek.TUESDAY;
                            return false;
                        }, boxShape(bNight)),
                new OracleZoneSpec(
                        new RestrictedZone("z-disabled", "NO_FLY_ZONE", 0.0, 200.0, "active", List.of(rectRing(bDisabled)),
                                null, null, null, null, null, null, Map.of("enabled", false)),
                        true, "no_fly_zone", "prohibited", "AGL", 0.0, 200.0, false, false, t -> false, boxShape(bDisabled)),
                new OracleZoneSpec(
                        new RestrictedZone("z-diamond", "NO_FLY_ZONE", 10.0, 170.0, "active", List.of(List.of(
                                List.of(dCLon, dCLat - dRad), List.of(dCLon + dRad, dCLat),
                                List.of(dCLon, dCLat + dRad), List.of(dCLon - dRad, dCLat),
                                List.of(dCLon, dCLat - dRad)))),
                        true, "no_fly_zone", "prohibited", "AGL", 10.0, 170.0, false, false, t -> true, diamondShape(dCLat, dCLon, dRad)));
    }

    private static Set<String> evaluateOracle(List<OracleZoneSpec> specs, List<PathPoint3D> path, ZonedDateTime when) {
        Set<String> out = new LinkedHashSet<>();
        if (path.size() == 1) {
            PathPoint3D pt = path.getFirst();
            for (OracleZoneSpec z : specs) {
                if (!z.activeStatus() || !z.effective().test(when) || !z.shape().contains(pt.lat(), pt.lon())) continue;
                boolean below = z.floor() != null && z.floor() > 0.0 && pt.alt() < z.floor();
                boolean above = z.ceiling() != null && z.ceiling() > 0.0 && pt.alt() > z.ceiling();
                String sev = null;
                if (!"no_restriction".equals(z.restriction())) {
                    if (!below && !above) sev = "prohibited".equals(z.restriction()) ? "critical" : "warning";
                } else if (z.ceiling() != null && pt.alt() > z.ceiling()) {
                    sev = "warning";
                } else if (below && z.hubCorridor()) {
                    boolean inHub = specs.stream().anyMatch(h -> h.activeStatus() && h.hubZone() && h.effective().test(when)
                            && (h.floor() == null || pt.alt() >= h.floor())
                            && (h.ceiling() == null || pt.alt() <= h.ceiling())
                            && h.shape().contains(pt.lat(), pt.lon()));
                    if (!inHub) sev = "warning";
                }
                if (sev != null) out.add(0 + "|" + z.zone().id() + "|" + z.normType() + "|" + z.restriction() + "|" + z.verticalRef() + "|" + sev);
            }
            return out;
        }
        PathPoint3D gStart = path.getFirst().alt() <= 2.0 ? path.getFirst() : null;
        PathPoint3D gEnd = path.getLast().alt() <= 2.0 ? path.getLast() : null;
        for (int seg = 0; seg < path.size() - 1; seg++) {
            PathPoint3D a = path.get(seg);
            PathPoint3D b = path.get(seg + 1);
            for (OracleZoneSpec z : specs) {
                if (!z.activeStatus() || !z.effective().test(when)) continue;
                String sev = null;
                if (!"no_restriction".equals(z.restriction())) {
                    double lo = z.floor() != null && z.floor() > 0.0 ? z.floor() : Double.NEGATIVE_INFINITY;
                    double hi = z.ceiling() != null && z.ceiling() > 0.0 ? z.ceiling() : Double.POSITIVE_INFINITY;
                    Span altSpan = altInterval(a.alt(), b.alt(), lo, hi, false, false);
                    if (altSpan != null && !z.shape().clip(a.lat(), a.lon(), b.lat(), b.lon(), altSpan.s(), altSpan.e()).isEmpty()) {
                        sev = "prohibited".equals(z.restriction()) ? "critical" : "warning";
                    }
                } else {
                    boolean hit = false;
                    if (z.ceiling() != null) {
                        Span iv = altInterval(a.alt(), b.alt(), z.ceiling(), Double.POSITIVE_INFINITY, true, false);
                        if (iv != null && !z.shape().clip(a.lat(), a.lon(), b.lat(), b.lon(), iv.s(), iv.e()).isEmpty()) hit = true;
                    }
                    if (!hit && z.hubCorridor() && z.floor() != null && z.floor() > 0.0) {
                        Span iv = altInterval(a.alt(), b.alt(), Double.NEGATIVE_INFINITY, z.floor(), false, true);
                        List<Span> rem = iv != null ? z.shape().clip(a.lat(), a.lon(), b.lat(), b.lon(), iv.s(), iv.e()) : List.of();
                        for (OracleZoneSpec h : specs) {
                            if (rem.isEmpty()) break;
                            if (!h.activeStatus() || !h.hubZone() || !h.effective().test(when)) continue;
                            double hLo = h.floor() != null ? h.floor() : Double.NEGATIVE_INFINITY;
                            double hHi = h.ceiling() != null ? h.ceiling() : Double.POSITIVE_INFINITY;
                            Span hIv = altInterval(a.alt(), b.alt(), hLo, hHi, false, false);
                            if (hIv != null) {
                                rem = subtract(rem, h.shape().clip(a.lat(), a.lon(), b.lat(), b.lon(), hIv.s(), hIv.e()));
                            }
                        }
                        if (gStart != null) rem = subtract(rem, circleSpan(a, b, gStart, 120.0));
                        if (gEnd != null) rem = subtract(rem, circleSpan(a, b, gEnd, 120.0));
                        hit = !rem.isEmpty();
                    }
                    if (hit) sev = "warning";
                }
                if (sev != null) out.add(seg + "|" + z.zone().id() + "|" + z.normType() + "|" + z.restriction() + "|" + z.verticalRef() + "|" + sev);
            }
        }
        return out;
    }

    private static List<List<Double>> rectRing(Box b) {
        return rectRing(b.minLat(), b.maxLat(), b.minLon(), b.maxLon());
    }

    private static List<List<Double>> rectRing(double minLat, double maxLat, double minLon, double maxLon) {
        return List.of(
                List.of(minLon, minLat), List.of(maxLon, minLat),
                List.of(maxLon, maxLat), List.of(minLon, maxLat),
                List.of(minLon, minLat));
    }

    private static ShapeOracle boxShape(Box b) {
        return new ShapeOracle() {
            @Override
            public boolean contains(double lat, double lon) {
                return b.contains(lat, lon);
            }

            @Override
            public List<Span> clip(double lat1, double lon1, double lat2, double lon2, double tMin, double tMax) {
                Span sLat = altInterval(lat1, lat2, b.minLat(), b.maxLat(), false, false);
                Span sLon = altInterval(lon1, lon2, b.minLon(), b.maxLon(), false, false);
                if (sLat == null || sLon == null) return List.of();
                double s = Math.max(tMin, Math.max(sLat.s(), sLon.s()));
                double e = Math.min(tMax, Math.min(sLat.e(), sLon.e()));
                return s <= e ? List.of(new Span(s, e)) : List.of();
            }
        };
    }

    private static ShapeOracle holedBoxShape(Box outer, Box hole) {
        ShapeOracle o = boxShape(outer);
        ShapeOracle h = boxShape(hole);
        return new ShapeOracle() {
            @Override
            public boolean contains(double lat, double lon) {
                return outer.contains(lat, lon) && !hole.contains(lat, lon);
            }

            @Override
            public List<Span> clip(double lat1, double lon1, double lat2, double lon2, double tMin, double tMax) {
                return subtract(o.clip(lat1, lon1, lat2, lon2, tMin, tMax), h.clip(lat1, lon1, lat2, lon2, tMin, tMax));
            }
        };
    }

    private static ShapeOracle diamondShape(double cLat, double cLon, double r) {
        return new ShapeOracle() {
            @Override
            public boolean contains(double lat, double lon) {
                return Math.abs(lat - cLat) + Math.abs(lon - cLon) <= r;
            }

            @Override
            public List<Span> clip(double lat1, double lon1, double lat2, double lon2, double tMin, double tMax) {
                double lo = tMin, hi = tMax;
                double[][] planes = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
                for (double[] p : planes) {
                    double v0 = p[0] * (lat1 - cLat) + p[1] * (lon1 - cLon) - r;
                    double dv = p[0] * (lat2 - lat1) + p[1] * (lon2 - lon1);
                    if (Math.abs(dv) <= 1e-15) {
                        if (v0 > 0.0) return List.of();
                    } else {
                        double t = -v0 / dv;
                        if (dv > 0.0) hi = Math.min(hi, t);
                        else lo = Math.max(lo, t);
                    }
                    if (lo > hi) return List.of();
                }
                return List.of(new Span(lo, hi));
            }
        };
    }

    private static Span altInterval(double a1, double a2, double lo, double hi, boolean strictLo, boolean strictHi) {
        double d = a2 - a1;
        if (Math.abs(d) <= 1e-12) {
            boolean okLo = strictLo ? a1 > lo + 1e-12 : a1 >= lo - 1e-12;
            boolean okHi = strictHi ? a1 < hi - 1e-12 : a1 <= hi + 1e-12;
            return okLo && okHi ? new Span(0.0, 1.0) : null;
        }
        double tLo = Double.isFinite(lo) ? (lo - a1) / d : (d > 0 ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY);
        double tHi = Double.isFinite(hi) ? (hi - a1) / d : (d > 0 ? Double.POSITIVE_INFINITY : Double.NEGATIVE_INFINITY);
        double s = Math.max(0.0, Math.min(tLo, tHi));
        double e = Math.min(1.0, Math.max(tLo, tHi));
        if (s > e) return null;
        if ((strictLo || strictHi) && e - s <= 1e-12) {
            double mid = a1 + 0.5 * (s + e) * d;
            boolean okLo = strictLo ? mid > lo + 1e-12 : mid >= lo - 1e-12;
            boolean okHi = strictHi ? mid < hi - 1e-12 : mid <= hi + 1e-12;
            return okLo && okHi ? new Span(s, e) : null;
        }
        return new Span(s, e);
    }

    private static List<Span> circleSpan(PathPoint3D a, PathPoint3D b, PathPoint3D c, double radiusM) {
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(c.lat())));
        double mLon = METERS_PER_DEG_LAT * cosLat;
        double x1 = (a.lon() - c.lon()) * mLon, y1 = (a.lat() - c.lat()) * METERS_PER_DEG_LAT;
        double dx = (b.lon() - a.lon()) * mLon, dy = (b.lat() - a.lat()) * METERS_PER_DEG_LAT;
        double qa = dx * dx + dy * dy;
        double qc = x1 * x1 + y1 * y1 - radiusM * radiusM;
        if (qa <= 1e-9) return qc <= 0.0 ? List.of(new Span(0.0, 1.0)) : List.of();
        double qb = 2.0 * (x1 * dx + y1 * dy);
        double disc = qb * qb - 4.0 * qa * qc;
        if (disc < 0.0) return List.of();
        double sq = Math.sqrt(disc);
        double t1 = Math.max(0.0, (-qb - sq) / (2.0 * qa));
        double t2 = Math.min(1.0, (-qb + sq) / (2.0 * qa));
        return t1 <= t2 ? List.of(new Span(t1, t2)) : List.of();
    }

    private static List<Span> subtract(List<Span> base, List<Span> remove) {
        List<Span> cur = base;
        for (Span r : remove) {
            if (cur.isEmpty()) return List.of();
            List<Span> next = new ArrayList<>();
            for (Span iv : cur) {
                if (r.e() <= iv.s() + 1e-11 || r.s() >= iv.e() - 1e-11) {
                    next.add(iv);
                } else {
                    if (r.s() > iv.s() + 1e-11) next.add(new Span(iv.s(), r.s()));
                    if (r.e() < iv.e() - 1e-11) next.add(new Span(r.e(), iv.e()));
                }
            }
            cur = next;
        }
        return cur;
    }
}
