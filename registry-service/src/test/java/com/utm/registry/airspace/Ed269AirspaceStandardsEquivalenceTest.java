package com.utm.registry.airspace;

import com.utm.registry.airspace.domain.engine.Ed269RestrictionPolicy;
import com.utm.registry.airspace.domain.engine.PolygonSpatialEngine;
import com.utm.registry.airspace.domain.engine.SpatialGrid;
import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import com.utm.registry.airspace.domain.model.FlattenedPolygon;
import com.utm.registry.airspace.domain.model.FlattenedRing;
import com.utm.registry.airspace.domain.model.ParametricInterval;
import com.utm.registry.airspace.domain.model.ParsedSchedule;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import com.utm.registry.airspace.domain.model.ZonePolicyProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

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

    @Test
    @DisplayName("Hierarchical SpatialGrid matches brute-force scan across 10,000 points over local, regional, multi-hole, and FIR zones")
    void hierarchicalSpatialGrid_tenThousandPoints_matchesBruteForceAcrossAllTiers() {
        Random rng = new Random(20261216L + 501L);
        List<ZoneFixture> zones = buildWave5SyntheticAirspace(rng);
        List<ZoneFixture> shuffled = new ArrayList<>(zones);
        Collections.shuffle(shuffled, new Random(99L));
        SpatialGrid<ZoneFixture> grid = SpatialGrid.build(shuffled, z -> z.flat().bbox(), ZoneFixture::order);
        int pointCount = Math.max(10_000, SAMPLES);

        for (int i = 0; i < pointCount; i++) {
            double lat = (i % 20 == 0) ? (-10.0 + rng.nextDouble() * 40.0) : (9.0 + rng.nextDouble() * 6.0);
            double lon = (i % 20 == 0) ? (95.0 + rng.nextDouble() * 35.0) : (104.5 + rng.nextDouble() * 6.0);
            double alt = rng.nextDouble() * 250.0;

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
    @DisplayName("Hierarchical queryBbox and clipSegmentToPolygon match reference oracle within 1e-12 across 5,000 random 3D segments")
    void clipSegmentToPolygon_fiveThousandSegments_matchesReferenceOracleExactly() {
        Random rng = new Random(20261216L + 502L);
        List<ZoneFixture> zones = buildWave5SyntheticAirspace(rng);
        SpatialGrid<ZoneFixture> grid = SpatialGrid.build(zones, z -> z.flat().bbox(), ZoneFixture::order);
        int segmentCount = Math.max(5_000, SAMPLES / 2);

        for (int i = 0; i < segmentCount; i++) {
            double lat1 = 9.0 + rng.nextDouble() * 6.0;
            double lon1 = 104.5 + rng.nextDouble() * 6.0;
            double lat2;
            double lon2;
            if (i % 50 == 0) {
                lat2 = lat1;
                lon2 = lon1;
            } else if (i % 25 == 0) {
                ZoneFixture target = zones.get(rng.nextInt(zones.size()));
                double[] bb = target.flat().bbox();
                lat1 = bb[0];
                lat2 = bb[0];
                lon1 = bb[2] - 0.05;
                lon2 = bb[3] + 0.05;
            } else {
                double span = (i % 10 == 0) ? 2.5 : 0.4;
                lat2 = lat1 + (rng.nextDouble() - 0.5) * span;
                lon2 = lon1 + (rng.nextDouble() - 0.5) * span;
            }
            double tMin = (i % 7 == 0) ? rng.nextDouble() * 0.4 : 0.0;
            double tMax = (i % 7 == 0) ? tMin + rng.nextDouble() * (1.0 - tMin) : 1.0;
            double minLat = Math.min(lat1, lat2);
            double maxLat = Math.max(lat1, lat2);
            double minLon = Math.min(lon1, lon2);
            double maxLon = Math.max(lon1, lon2);

            List<Integer> expectedOrders = new ArrayList<>();
            List<List<ParametricInterval>> expectedIntervals = new ArrayList<>();
            for (ZoneFixture z : zones) {
                List<ParametricInterval> ref = referenceClipSegmentToPolygon(lat1, lon1, lat2, lon2, tMin, tMax, z.flat());
                if (!ref.isEmpty()) {
                    expectedOrders.add(z.order());
                    expectedIntervals.add(ref);
                }
            }

            List<Integer> actualOrders = new ArrayList<>();
            List<List<ParametricInterval>> actualIntervals = new ArrayList<>();
            for (ZoneFixture z : grid.queryBbox(minLat, maxLat, minLon, maxLon, zones, ZoneFixture::order)) {
                List<ParametricInterval> got = spatial.clipSegmentToPolygon(lat1, lon1, lat2, lon2, tMin, tMax, z.flat());
                if (!got.isEmpty()) {
                    actualOrders.add(z.order());
                    actualIntervals.add(got);
                }
            }
            assertThat(actualOrders).as("segment %d matched zone order", i).isEqualTo(expectedOrders);
            for (int k = 0; k < expectedIntervals.size(); k++) {
                List<ParametricInterval> expList = expectedIntervals.get(k);
                List<ParametricInterval> actList = actualIntervals.get(k);
                assertThat(actList).as("segment %d zone %d interval count", i, expectedOrders.get(k))
                        .hasSameSizeAs(expList);
                for (int m = 0; m < expList.size(); m++) {
                    assertThat(actList.get(m).start()).isCloseTo(expList.get(m).start(), within(1e-12));
                    assertThat(actList.get(m).end()).isCloseTo(expList.get(m).end(), within(1e-12));
                }
            }
        }
    }

    private List<ZoneFixture> buildWave5SyntheticAirspace(Random rng) {
        List<ZoneFixture> zones = new ArrayList<>(145);
        AirspaceRestriction[] restrictions = AirspaceRestriction.values();
        int order = 0;
        for (int i = 0; i < 100; i++) {
            double lat = 9.5 + rng.nextDouble() * 5.0;
            double lon = 105.0 + rng.nextDouble() * 5.0;
            double half = 0.008 + rng.nextDouble() * 0.03;
            zones.add(toFixture(order++, boxPolygon(lat, lon, half, 0.0), restrictions[i % restrictions.length], rng));
        }
        for (int i = 0; i < 30; i++) {
            double lat = 9.5 + rng.nextDouble() * 5.0;
            double lon = 105.0 + rng.nextDouble() * 5.0;
            double half = 0.25 + rng.nextDouble() * 1.25;
            zones.add(toFixture(order++, boxPolygon(lat, lon, half, 0.0), restrictions[i % restrictions.length], rng));
        }
        for (int i = 0; i < 10; i++) {
            double lat = 10.0 + rng.nextDouble() * 4.0;
            double lon = 105.5 + rng.nextDouble() * 4.0;
            double half = 0.4 + rng.nextDouble() * 0.6;
            zones.add(toFixture(order++, multiHolePolygon(lat, lon, half, 2 + (i % 2)),
                    restrictions[i % restrictions.length], rng));
        }
        for (int i = 0; i < 5; i++) {
            double lat = 10.0 + rng.nextDouble() * 4.0;
            double lon = 105.0 + rng.nextDouble() * 6.0;
            double half = 6.0 + rng.nextDouble() * 3.0;
            zones.add(toFixture(order++, boxPolygon(lat, lon, half, 0.0), restrictions[i % restrictions.length], rng));
        }
        return zones;
    }

    private static List<List<List<Double>>> multiHolePolygon(double cLat, double cLon, double half, int holeCount) {
        List<List<List<Double>>> rings = new ArrayList<>(1 + holeCount);
        rings.add(List.of(
                List.of(cLon - half, cLat - half), List.of(cLon + half, cLat - half),
                List.of(cLon + half, cLat + half), List.of(cLon - half, cLat + half),
                List.of(cLon - half, cLat - half)));
        double holeHalf = half * 0.14;
        for (int h = 0; h < holeCount; h++) {
            double offsetLon = (h - 0.5 * (holeCount - 1)) * half * 0.55;
            double offsetLat = (h % 2 == 0 ? 1.0 : -1.0) * half * 0.25;
            double hLat = cLat + offsetLat;
            double hLon = cLon + offsetLon;
            rings.add(List.of(
                    List.of(hLon - holeHalf, hLat - holeHalf), List.of(hLon + holeHalf, hLat - holeHalf),
                    List.of(hLon + holeHalf, hLat + holeHalf), List.of(hLon - holeHalf, hLat + holeHalf),
                    List.of(hLon - holeHalf, hLat - holeHalf)));
        }
        return rings;
    }

    private List<ParametricInterval> referenceClipSegmentToPolygon(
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
        if (segMaxLat < bbox[0] - 1e-12 || segMinLat > bbox[1] + 1e-12
                || segMaxLon < bbox[2] - 1e-12 || segMinLon > bbox[3] + 1e-12) {
            return List.of();
        }
        if (tMax - tMin <= 1e-11 || (Math.abs(dLat) <= 1e-14 && Math.abs(dLon) <= 1e-14)) {
            double midT = 0.5 * (tMin + tMax);
            return spatial.isPointInPolygon(lat1 + midT * dLat, lon1 + midT * dLon, polygon)
                    ? List.of(new ParametricInterval(tMin, tMax)) : List.of();
        }
        double[] ts = new double[16];
        int[] countBox = new int[]{2};
        ts[0] = tMin;
        ts[1] = tMax;
        ts = referenceCollectCrossings(lat1, lon1, dLat, dLon, tMin, tMax,
                segMinLat, segMaxLat, segMinLon, segMaxLon, polygon.exterior(), ts, countBox);
        for (FlattenedRing hole : polygon.holes()) {
            ts = referenceCollectCrossings(lat1, lon1, dLat, dLon, tMin, tMax,
                    segMinLat, segMaxLat, segMinLon, segMaxLon, hole, ts, countBox);
        }
        int count = countBox[0];
        Arrays.sort(ts, 0, count);
        List<ParametricInterval> result = new ArrayList<>(2);
        double prevT = ts[0];
        for (int k = 1; k < count; k++) {
            double nextT = ts[k];
            if (nextT - prevT <= 1e-11) {
                continue;
            }
            double midT = 0.5 * (prevT + nextT);
            if (spatial.isPointInPolygon(lat1 + midT * dLat, lon1 + midT * dLon, polygon)) {
                if (!result.isEmpty() && Math.abs(result.getLast().end() - prevT) <= 1e-9) {
                    ParametricInterval last = result.removeLast();
                    result.add(new ParametricInterval(last.start(), nextT));
                } else {
                    result.add(new ParametricInterval(prevT, nextT));
                }
            }
            prevT = nextT;
        }
        return result;
    }

    private static double[] referenceCollectCrossings(
            double lat1, double lon1, double dLat, double dLon, double tMin, double tMax,
            double segMinLat, double segMaxLat, double segMinLon, double segMaxLon,
            FlattenedRing ring, double[] ts, int[] countBox) {
        if (ring == null || segMaxLat < ring.minLat() - 1e-12 || segMinLat > ring.maxLat() + 1e-12
                || segMaxLon < ring.minLon() - 1e-12 || segMinLon > ring.maxLon() + 1e-12) {
            return ts;
        }
        double[] xs = ring.lons();
        double[] ys = ring.lats();
        int n = xs.length;
        double segLenSq = dLon * dLon + dLat * dLat;
        for (int i = 0; i < n; i++) {
            int next = (i + 1 == n) ? 0 : i + 1;
            double cx = xs[i];
            double cy = ys[i];
            double ex = xs[next] - cx;
            double ey = ys[next] - cy;
            double rxs = dLon * ey - dLat * ex;
            double qpx = cx - lon1;
            double qpy = cy - lat1;
            if (Math.abs(rxs) > 1e-15) {
                double t = (qpx * ey - qpy * ex) / rxs;
                if (t < tMin - 1e-11 || t > tMax + 1e-11) continue;
                double u = (qpx * dLat - qpy * dLon) / rxs;
                if (u < -1e-11 || u > 1.0 + 1e-11) continue;
                ts = appendRef(ts, countBox, Math.max(tMin, Math.min(tMax, t)));
            } else if (segLenSq > 1e-24 && Math.abs(qpx * dLat - qpy * dLon) <= 1e-12 * Math.sqrt(segLenSq)) {
                double tC = ((cx - lon1) * dLon + (cy - lat1) * dLat) / segLenSq;
                double tD = ((xs[next] - lon1) * dLon + (ys[next] - lat1) * dLat) / segLenSq;
                double lo = Math.max(tMin, Math.min(tC, tD));
                double hi = Math.min(tMax, Math.max(tC, tD));
                if (lo <= hi) {
                    ts = appendRef(ts, countBox, lo);
                    ts = appendRef(ts, countBox, hi);
                }
            }
        }
        return ts;
    }

    private static double[] appendRef(double[] ts, int[] countBox, double val) {
        int c = countBox[0];
        if (c == ts.length) {
            ts = Arrays.copyOf(ts, ts.length * 2);
        }
        ts[c] = val;
        countBox[0] = c + 1;
        return ts;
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
