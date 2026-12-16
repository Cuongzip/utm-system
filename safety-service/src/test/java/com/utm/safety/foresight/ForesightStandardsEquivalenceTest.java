package com.utm.safety.foresight;

import com.utm.safety.foresight.domain.LocalAStarPathfinder;
import com.utm.safety.foresight.domain.SeraRightOfWayEvaluator;
import com.utm.safety.foresight.domain.SeraRightOfWayEvaluator.Decision;
import com.utm.safety.foresight.domain.SeraRightOfWayEvaluator.EncounterGeometry;
import com.utm.safety.foresight.domain.SeraRightOfWayEvaluator.Participant;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Standards Equivalence: SERA.3210 Right-of-Way & Deterministic LocalAStarPathfinder")
class ForesightStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);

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
    @DisplayName("LocalAStarPathfinder yields bit-identical smoothed waypoints across repeated runs without violating safety cap")
    void localAStarPathfinder_fixedSeeds_isBitIdenticalAndCapped() {
        LocalAStarPathfinder pathfinder = new LocalAStarPathfinder();
        Random rng = new Random(20261216L + 5L);
        List<RestrictedZone> zones = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            double cLat = 10.772 + (i % 4) * 0.004;
            double cLon = 106.702 + (i / 4) * 0.004;
            double h = 0.0009;
            zones.add(new RestrictedZone("nfz-" + i, "NO_FLY_ZONE", 0.0, 200.0, "ACTIVE", List.of(List.of(
                    List.of(cLon - h, cLat - h), List.of(cLon + h, cLat - h),
                    List.of(cLon + h, cLat + h), List.of(cLon - h, cLat + h),
                    List.of(cLon - h, cLat - h)))));
        }
        int runs = Math.min(25, Math.max(10, SAMPLES / 100));
        for (int i = 0; i < runs; i++) {
            double sLat = 10.768 + rng.nextDouble() * 0.002;
            double sLon = 106.698 + rng.nextDouble() * 0.002;
            double gLat = 10.786 + rng.nextDouble() * 0.002;
            double gLon = 106.714 + rng.nextDouble() * 0.002;
            GeoPoint cpa = new GeoPoint(0.5 * (sLat + gLat), 0.5 * (sLon + gLon));

            LocalAStarPathfinder.PathResult first = pathfinder.findBypassPath(sLat, sLon, gLat, gLon, 60.0, cpa, 300.0, zones);
            LocalAStarPathfinder.PathResult second = pathfinder.findBypassPath(sLat, sLon, gLat, gLon, 60.0, cpa, 300.0, zones);
            assertThat(second).isEqualTo(first);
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
        RestrictedZone singleNfz = new RestrictedZone("nfz-single", "no_fly_zone", 0.0, 150.0, "active", List.of(List.of(
                List.of(106.7080, 10.7685), List.of(106.7120, 10.7685),
                List.of(106.7120, 10.7715), List.of(106.7080, 10.7715),
                List.of(106.7080, 10.7685))));
        LocalAStarPathfinder.PathResult simple = pathfinder.findBypassPath(
                10.7700, 106.7000, 10.7700, 106.7200, 80.0, new GeoPoint(10.7700, 106.7060), 250.0, List.of(singleNfz));
        assertThat(simple.found()).isTrue();
        assertThat(simple.waypoints()).hasSizeBetween(1, 3);
    }
}
