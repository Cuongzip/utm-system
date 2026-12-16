package com.utm.registry.airspace;

import com.utm.registry.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.registry.airspace.domain.engine.PolygonSpatialEngine;
import com.utm.registry.airspace.domain.engine.SpatialGrid;
import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import com.utm.registry.airspace.domain.model.FlattenedPolygon;
import com.utm.registry.airspace.domain.model.ParametricInterval;
import com.utm.registry.airspace.domain.model.ParsedSchedule;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import com.utm.registry.airspace.domain.model.ZonePolicyProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Standards Equivalence: EUROCAE ED-269 SpatialGrid, Polygon Engine & Restriction Policy")
class Ed269AirspaceStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);

    private final PolygonSpatialEngine spatial = new PolygonSpatialEngine();
    private final Ed269RestrictionPolicy policy = new Ed269RestrictionPolicy();

    private record ZoneFixture(int order, List<List<List<Double>>> raw, FlattenedPolygon flat, ZonePolicyProfile profile) {
    }

    @Test
    @DisplayName("SpatialGrid queryPoint plus FlattenedPolygon PIP matches brute-force full-zone scan over small, holed, and overflow zones")
    void spatialGridPointCheck_mixedSmallHoledAndOverflow_matchesFullScan() {
        Random rng = new Random(20261216L);
        List<ZoneFixture> zones = buildMixedZones(rng, 100, 20);
        SpatialGrid<ZoneFixture> grid = SpatialGrid.build(zones, z -> z.flat().bbox(), ZoneFixture::order);

        for (int i = 0; i < SAMPLES; i++) {
            double lat = 10.2 + rng.nextDouble() * 1.4;
            double lon = 106.1 + rng.nextDouble() * 1.4;
            double alt = rng.nextDouble() * 200.0;

            List<Integer> expected = new ArrayList<>();
            for (ZoneFixture z : zones) {
                if (referencePointInPolygon(lat, lon, z.raw()) && policy.canPointViolateByAltitude(z.profile(), alt)) {
                    expected.add(z.order());
                }
            }
            List<Integer> actual = new ArrayList<>();
            for (ZoneFixture z : grid.queryPoint(lat, lon, ZoneFixture::order)) {
                if (spatial.isPointInPolygon(lat, lon, z.flat()) && policy.canPointViolateByAltitude(z.profile(), alt)) {
                    actual.add(z.order());
                }
            }
            assertThat(actual).as("point %d (%.6f, %.6f, %.1f)", i, lat, lon, alt).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("SpatialGrid queryBbox and analytical clipSegmentToPolygon match full-zone scan and dense interior sampling")
    void clipSegmentToPolygon_random3DSegments_matchesFullScanAndDenseOracle() {
        Random rng = new Random(20261216L + 7L);
        List<ZoneFixture> zones = buildMixedZones(rng, 60, 15);
        SpatialGrid<ZoneFixture> grid = SpatialGrid.build(zones, z -> z.flat().bbox(), ZoneFixture::order);
        int segmentCount = Math.max(500, SAMPLES / 2);

        for (int i = 0; i < segmentCount; i++) {
            double lat1 = 10.25 + rng.nextDouble() * 1.3;
            double lon1 = 106.15 + rng.nextDouble() * 1.3;
            double lat2 = lat1 + (rng.nextDouble() - 0.5) * 0.25;
            double lon2 = lon1 + (rng.nextDouble() - 0.5) * 0.25;
            double minLat = Math.min(lat1, lat2);
            double maxLat = Math.max(lat1, lat2);
            double minLon = Math.min(lon1, lon2);
            double maxLon = Math.max(lon1, lon2);

            List<Integer> expectedHits = new ArrayList<>();
            for (ZoneFixture z : zones) {
                List<ParametricInterval> clipped = spatial.clipSegmentToPolygon(lat1, lon1, lat2, lon2, 0.0, 1.0, z.flat());
                if (!clipped.isEmpty()) {
                    expectedHits.add(z.order());
                }
                if (i < 150) {
                    assertClipMatchesMidpointOracle(lat1, lon1, lat2, lon2, z.raw(), clipped);
                }
            }
            List<Integer> actualHits = new ArrayList<>();
            for (ZoneFixture z : grid.queryBbox(minLat, maxLat, minLon, maxLon, zones, ZoneFixture::order)) {
                if (!spatial.clipSegmentToPolygon(lat1, lon1, lat2, lon2, 0.0, 1.0, z.flat()).isEmpty()) {
                    actualHits.add(z.order());
                }
            }
            assertThat(actualHits).as("segment %d", i).isEqualTo(expectedHits);
        }
    }

    @Test
    @DisplayName("ED-269 restriction policy enforces two-axis precedence, condition length limit, and altitude bands")
    void ed269Policy_twoAxisRules_matchSpecification() {
        assertThat(policy.isConditionExpressionValid("x".repeat(10_000))).isTrue();
        assertThat(policy.isConditionExpressionValid("x".repeat(10_001))).isFalse();
        assertThat(policy.resolveVerticalReference(null)).isEqualTo(VerticalReferenceType.AGL);
        assertThat(policy.resolveEffectiveRestriction(
                AirspaceRestriction.NO_RESTRICTION, AirspaceZoneType.CONTROLLED, Map.of("prohibited", true)))
                .isEqualTo(AirspaceRestriction.PROHIBITED);
        assertThat(policy.resolveEffectiveRestriction(
                null, AirspaceZoneType.CONTROLLED, Map.of("authorizationRequired", true)))
                .isEqualTo(AirspaceRestriction.REQ_AUTHORISATION);
        assertThat(policy.resolveEffectiveReason(null, AirspaceZoneType.EMERGENCY_EXCLUSION))
                .isEqualTo(AirspaceReason.EMERGENCY);
        assertThat(policy.areAltitudeBoundsValid(0.0, 120.0)).isTrue();
        assertThat(policy.areAltitudeBoundsValid(120.0, 120.0)).isFalse();
    }

    private void assertClipMatchesMidpointOracle(
            double lat1, double lon1, double lat2, double lon2,
            List<List<List<Double>>> raw, List<ParametricInterval> clipped) {
        double prev = 0.0;
        for (ParametricInterval iv : clipped) {
            assertThat(iv.start()).isGreaterThanOrEqualTo(prev - 1e-9);
            assertThat(iv.end()).isGreaterThan(iv.start());
            if (iv.end() - iv.start() > 1e-6) {
                double midIn = 0.5 * (iv.start() + iv.end());
                assertThat(referencePointInPolygon(lat1 + midIn * (lat2 - lat1), lon1 + midIn * (lon2 - lon1), raw))
                        .isTrue();
            }
            if (iv.start() - prev > 1e-6) {
                double midOut = 0.5 * (prev + iv.start());
                assertThat(referencePointInPolygon(lat1 + midOut * (lat2 - lat1), lon1 + midOut * (lon2 - lon1), raw))
                        .isFalse();
            }
            prev = iv.end();
        }
        if (1.0 - prev > 1e-6) {
            double midTail = 0.5 * (prev + 1.0);
            assertThat(referencePointInPolygon(lat1 + midTail * (lat2 - lat1), lon1 + midTail * (lon2 - lon1), raw))
                    .isFalse();
        }
    }

    private List<ZoneFixture> buildMixedZones(Random rng, int localCount, int overflowCount) {
        List<ZoneFixture> zones = new ArrayList<>(localCount + overflowCount);
        AirspaceRestriction[] restrictions = AirspaceRestriction.values();
        int order = 0;
        for (int i = 0; i < localCount; i++) {
            double lat = 10.3 + rng.nextDouble() * 1.1;
            double lon = 106.2 + rng.nextDouble() * 1.1;
            double half = 0.008 + rng.nextDouble() * 0.025;
            boolean withHole = (i % 4 == 0);
            List<List<List<Double>>> raw = boxPolygon(lat, lon, half, withHole ? half * 0.4 : 0.0);
            zones.add(toFixture(order++, raw, restrictions[i % restrictions.length], rng));
        }
        for (int i = 0; i < overflowCount; i++) {
            double lat = 10.4 + rng.nextDouble() * 0.9;
            double lon = 106.3 + rng.nextDouble() * 0.9;
            double half = 0.32 + rng.nextDouble() * 0.15;
            List<List<List<Double>>> raw = boxPolygon(lat, lon, half, (i % 2 == 0) ? half * 0.35 : 0.0);
            zones.add(toFixture(order++, raw, restrictions[i % restrictions.length], rng));
        }
        return zones;
    }

    private ZoneFixture toFixture(int order, List<List<List<Double>>> raw, AirspaceRestriction restriction, Random rng) {
        double floor = rng.nextBoolean() ? 0.0 : 20.0 + rng.nextInt(40);
        double ceiling = floor + 60.0 + rng.nextInt(100);
        ZonePolicyProfile profile = new ZonePolicyProfile(
                "zone-" + order, "Zone " + order, AirspaceZoneType.RESTRICTED,
                floor, ceiling, restriction, AirspaceReason.SENSITIVE, VerticalReferenceType.AGL,
                null, null, ParsedSchedule.ALWAYS_ACTIVE);
        return new ZoneFixture(order, raw, spatial.flattenPolygon(raw), profile);
    }

    private static List<List<List<Double>>> boxPolygon(double cLat, double cLon, double half, double holeHalf) {
        List<List<List<Double>>> rings = new ArrayList<>();
        rings.add(List.of(
                List.of(cLon - half, cLat - half),
                List.of(cLon + half, cLat - half),
                List.of(cLon + half, cLat + half),
                List.of(cLon - half, cLat + half),
                List.of(cLon - half, cLat - half)));
        if (holeHalf > 0.0) {
            rings.add(List.of(
                    List.of(cLon - holeHalf, cLat - holeHalf),
                    List.of(cLon + holeHalf, cLat - holeHalf),
                    List.of(cLon + holeHalf, cLat + holeHalf),
                    List.of(cLon - holeHalf, cLat + holeHalf),
                    List.of(cLon - holeHalf, cLat - holeHalf)));
        }
        return rings;
    }

    private static boolean referencePointInPolygon(double lat, double lon, List<List<List<Double>>> rings) {
        if (!rayCast(lat, lon, rings.getFirst())) {
            return false;
        }
        for (int i = 1; i < rings.size(); i++) {
            if (rayCast(lat, lon, rings.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean rayCast(double lat, double lon, List<List<Double>> ring) {
        boolean inside = false;
        for (int i = 0, j = ring.size() - 1; i < ring.size(); j = i++) {
            double xi = ring.get(i).get(0), yi = ring.get(i).get(1);
            double xj = ring.get(j).get(0), yj = ring.get(j).get(1);
            if (((yi > lat) != (yj > lat)) && (lon < (xj - xi) * (lat - yi) / (yj - yi) + xi)) {
                inside = !inside;
            }
        }
        return inside;
    }
}
