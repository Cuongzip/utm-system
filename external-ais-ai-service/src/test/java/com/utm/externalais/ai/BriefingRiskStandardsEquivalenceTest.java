package com.utm.externalais.ai;

import com.utm.externalais.ai.domain.BriefingDomainModels.AirspacePathCheck;
import com.utm.externalais.ai.domain.BriefingDomainModels.BriefingEvaluation;
import com.utm.externalais.ai.domain.BriefingDomainModels.BriefingPoint;
import com.utm.externalais.ai.domain.BriefingDomainModels.NotamNotice;
import com.utm.externalais.ai.domain.BriefingDomainModels.TrafficContact;
import com.utm.externalais.ai.domain.BriefingDomainModels.WeatherSnapshot;
import com.utm.externalais.ai.domain.BriefingRiskEvaluator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Standards Equivalence: BriefingRiskEvaluator vs Brute-Force Haversine Oracle")
class BriefingRiskStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);
    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final double METERS_PER_NM = 1852.0;

    private final BriefingRiskEvaluator evaluator = new BriefingRiskEvaluator();

    @Test
    @DisplayName("Traffic, NOTAM, and verdict outputs match independent brute-force Haversine oracle across randomized routes")
    void evaluate_randomizedRoutesTrafficAndNotams_matchesBruteForceOracle() {
        Random rng = new Random(20261216L);
        String[] weatherVerdicts = {"GO", "CAUTION", "MARGINAL", "NO_GO"};
        String[] notamSigs = {"info", "warning", "critical"};

        for (int i = 0; i < SAMPLES; i++) {
            double baseLat = 10.6 + rng.nextDouble() * 0.4;
            double baseLon = 106.5 + rng.nextDouble() * 0.4;
            double altM = 30.0 + rng.nextDouble() * 150.0;
            List<BriefingPoint> route = new ArrayList<>();
            int routeLen = 2 + rng.nextInt(6);
            for (int r = 0; r < routeLen; r++) {
                route.add(new BriefingPoint(baseLat + r * 0.01, baseLon + (r % 2) * 0.008, altM));
            }
            List<TrafficContact> traffic = new ArrayList<>();
            for (int t = 0; t < 15; t++) {
                boolean nullPos = (t == 0 && i % 11 == 0);
                traffic.add(new TrafficContact(
                        "HEX" + t, "CS" + t,
                        nullPos ? null : baseLat + (rng.nextDouble() - 0.5) * 0.18,
                        nullPos ? null : baseLon + (rng.nextDouble() - 0.5) * 0.18,
                        rng.nextDouble() * 6500.0,
                        rng.nextInt(10) == 0));
            }
            List<NotamNotice> notams = new ArrayList<>();
            for (int n = 0; n < 10; n++) {
                boolean nullGeo = (n == 0 && i % 13 == 0);
                Integer lowerFt = rng.nextBoolean() ? rng.nextInt(2500) : null;
                notams.add(new NotamNotice(
                        "N" + n, "Subj", notamSigs[rng.nextInt(notamSigs.length)], "W", "Text",
                        "2026-12-17T00:00:00Z", false, lowerFt,
                        nullGeo ? null : baseLat + (rng.nextDouble() - 0.5) * 0.25,
                        nullGeo ? null : baseLon + (rng.nextDouble() - 0.5) * 0.25,
                        nullGeo ? null : 0.5 + rng.nextDouble() * 3.0));
            }
            String wv = weatherVerdicts[rng.nextInt(weatherVerdicts.length)];
            WeatherSnapshot weather = new WeatherSnapshot(wv, "VFR", 5.0, "VVTS", List.of());
            AirspacePathCheck airspace = new AirspacePathCheck(true, List.of());

            BriefingEvaluation actual = evaluator.evaluate(route, altM, weather, airspace, traffic, notams);

            int warn = 0, caut = 0;
            double bestNm = Double.MAX_VALUE;
            String bestCallsign = null;
            for (TrafficContact ac : traffic) {
                if (Boolean.TRUE.equals(ac.onGround()) || ac.lat() == null || ac.lon() == null) continue;
                if (ac.altitudeFt() != null && ac.altitudeFt() > 5000.0) continue;
                double minNm = Double.MAX_VALUE;
                for (BriefingPoint p : route) {
                    minNm = Math.min(minNm, haversineNm(p.lat(), p.lon(), ac.lat(), ac.lon()));
                }
                if (minNm <= 1.5) warn++;
                else if (minNm <= 3.0) caut++;
                else continue;
                if (minNm < bestNm) {
                    bestNm = minNm;
                    bestCallsign = ac.callsign();
                }
            }
            double ceilingFt = altM * 3.28084 + 500.0;
            int rel = 0;
            long critNotam = 0;
            for (NotamNotice n : notams) {
                if (n.effectiveLowerFt() != null && n.effectiveLowerFt() > ceilingFt) continue;
                boolean hit = (n.latitude() == null || n.longitude() == null || n.radiusNm() == null);
                if (!hit) {
                    double reach = n.radiusNm() + 3.0;
                    for (BriefingPoint p : route) {
                        if (haversineNm(p.lat(), p.lon(), n.latitude(), n.longitude()) <= reach) {
                            hit = true;
                            break;
                        }
                    }
                }
                if (hit) {
                    rel++;
                    if ("critical".equalsIgnoreCase(n.significance())) critNotam++;
                }
            }
            int rank = "NO_GO".equals(wv) ? 2 : (("CAUTION".equals(wv) || "MARGINAL".equals(wv)) ? 1 : 0);
            if (warn > 0) rank = Math.max(rank, 2);
            else if (caut > 0) rank = Math.max(rank, 1);
            if (critNotam > 0) rank = Math.max(rank, 1);
            String expectedVerdict = rank == 2 ? "RED" : (rank == 1 ? "AMBER" : "GREEN");

            assertThat(actual.verdict()).as("case %d verdict", i).isEqualTo(expectedVerdict);
            assertThat(actual.trafficSection().get("warningCount")).isEqualTo(warn);
            assertThat(actual.trafficSection().get("cautionCount")).isEqualTo(caut);
            assertThat(actual.trafficSection().get("nearbyCount")).isEqualTo(warn + caut);
            @SuppressWarnings("unchecked")
            Map<String, Object> nearest = (Map<String, Object>) actual.trafficSection().get("nearest");
            if (bestCallsign == null) {
                assertThat(nearest).isNull();
            } else {
                assertThat(nearest.get("callsign")).isEqualTo(bestCallsign);
                assertThat(nearest.get("distanceNm")).isEqualTo(Math.round(bestNm * 100.0) / 100.0);
            }
            assertThat(actual.notamSection().get("relevantCount")).isEqualTo(rel);
            assertThat(actual.notamSection().get("criticalCount")).isEqualTo(critNotam);
        }
    }

    @Test
    @DisplayName("High-latitude, polar, antimeridian, variable-radius, boundary, empty-route, and non-finite cases match oracle")
    @SuppressWarnings("unchecked")
    void evaluate_extremeGeometriesAndBoundaries_matchesBruteForceOracle() {
        Random rng = new Random(90012026L);
        String[] sigs = {"info", "warning", "critical"};
        double[] radii = {-5.0, -3.0, 0.0, 0.25, 1.5, 3.0, 25.0, 250.0, 2000.0, 5000.0, Double.POSITIVE_INFINITY};

        for (int i = 0; i < SAMPLES; i++) {
            int mode = i % 5;
            double baseLat;
            double baseLon;
            if (mode == 0) {
                baseLat = (rng.nextBoolean() ? 1.0 : -1.0) * (60.0 + rng.nextDouble() * 29.8);
                baseLon = -180.0 + rng.nextDouble() * 360.0;
            } else if (mode == 1) {
                baseLat = -30.0 + rng.nextDouble() * 60.0;
                baseLon = rng.nextBoolean() ? 179.92 + rng.nextDouble() * 0.08 : -179.99 + rng.nextDouble() * 0.08;
            } else if (mode == 2) {
                baseLat = -70.0 + rng.nextDouble() * 140.0;
                baseLon = -180.0 + rng.nextDouble() * 360.0;
            } else if (mode == 3) {
                baseLat = 10.75;
                baseLon = 106.70;
            } else {
                baseLat = (rng.nextBoolean() ? 88.9 : -88.9) + rng.nextDouble() * 1.05;
                baseLon = 179.85;
            }
            List<BriefingPoint> route = new ArrayList<>();
            int routeLen = (i % 19 == 0) ? 0 : (1 + rng.nextInt(8));
            for (int r = 0; r < routeLen; r++) {
                double lat = Math.max(-90.0, Math.min(90.0, baseLat + (rng.nextDouble() - 0.5) * 0.15));
                double lon = baseLon + (rng.nextDouble() - 0.5) * 0.25;
                if (mode == 1 && lon > 180.0) lon -= 360.0;
                if (mode == 1 && lon < -180.0) lon += 360.0;
                route.add(new BriefingPoint(lat, lon, 100.0));
            }
            List<TrafficContact> traffic = new ArrayList<>();
            for (int t = 0; t < 16; t++) {
                if (t == 0 && i % 7 == 0) {
                    traffic.add(new TrafficContact("NAN", "CSNAN", Double.NaN, baseLon, 500.0, false));
                    continue;
                }
                double spread = (t % 3 == 0) ? 4.0 : 0.20;
                double tLat = Math.max(-90.0, Math.min(90.0, baseLat + (rng.nextDouble() - 0.5) * spread));
                double tLon = baseLon + (rng.nextDouble() - 0.5) * spread;
                if (mode == 1 && t % 2 == 0) tLon = -tLon;
                if (mode == 3 && t == 1 && !route.isEmpty()) {
                    BriefingPoint anchor = route.getFirst();
                    tLat = anchor.lat() + (1.5 * METERS_PER_NM) / (EARTH_RADIUS_M * Math.PI / 180.0);
                    tLon = anchor.lon();
                } else if (mode == 3 && t == 2 && !route.isEmpty()) {
                    BriefingPoint anchor = route.getFirst();
                    tLat = anchor.lat() + (3.0 * METERS_PER_NM) / (EARTH_RADIUS_M * Math.PI / 180.0);
                    tLon = anchor.lon();
                }
                traffic.add(new TrafficContact("H" + t, "C" + t, tLat, tLon, rng.nextDouble() * 5500.0, t % 9 == 0));
            }
            List<NotamNotice> notams = new ArrayList<>();
            for (int n = 0; n < 12; n++) {
                boolean nullGeo = (n == 0 && i % 11 == 0);
                double rad = radii[rng.nextInt(radii.length)];
                double nLat = Math.max(-90.0, Math.min(90.0, baseLat + (rng.nextDouble() - 0.5) * 6.0));
                double nLon = baseLon + (rng.nextDouble() - 0.5) * 6.0;
                if (mode == 1 && n % 2 == 0) nLon = -nLon;
                notams.add(new NotamNotice(
                        "X" + n, "S", sigs[rng.nextInt(sigs.length)], "W", "T", null, false,
                        rng.nextBoolean() ? rng.nextInt(2000) : null,
                        nullGeo ? null : nLat, nullGeo ? null : nLon, nullGeo ? null : rad));
            }
            BriefingEvaluation actual = evaluator.evaluate(
                    route, 100.0, new WeatherSnapshot("GO", "VFR", 4.0, "VVTS", List.of()),
                    new AirspacePathCheck(true, List.of()), traffic, notams);

            int warn = 0, caut = 0;
            double bestNm = Double.MAX_VALUE;
            String bestCallsign = null;
            for (TrafficContact ac : traffic) {
                if (Boolean.TRUE.equals(ac.onGround()) || ac.lat() == null || ac.lon() == null) continue;
                if (ac.altitudeFt() != null && ac.altitudeFt() > 5000.0) continue;
                double minNm = Double.MAX_VALUE;
                for (BriefingPoint p : route) {
                    minNm = Math.min(minNm, haversineNm(p.lat(), p.lon(), ac.lat(), ac.lon()));
                }
                if (minNm <= 1.5) warn++;
                else if (minNm <= 3.0) caut++;
                else continue;
                if (minNm < bestNm) {
                    bestNm = minNm;
                    bestCallsign = ac.callsign();
                }
            }
            double ceilingFt = 100.0 * 3.28084 + 500.0;
            int rel = 0;
            long crit = 0, nWarn = 0;
            List<String> expectedRefs = new ArrayList<>();
            for (NotamNotice n : notams) {
                if (n.effectiveLowerFt() != null && n.effectiveLowerFt() > ceilingFt) continue;
                boolean hit = (n.latitude() == null || n.longitude() == null || n.radiusNm() == null || route.isEmpty());
                if (!hit) {
                    double reach = n.radiusNm() + 3.0;
                    for (BriefingPoint p : route) {
                        if (haversineNm(p.lat(), p.lon(), n.latitude(), n.longitude()) <= reach) {
                            hit = true;
                            break;
                        }
                    }
                }
                if (hit) {
                    rel++;
                    if ("critical".equalsIgnoreCase(n.significance())) crit++;
                    if ("warning".equalsIgnoreCase(n.significance())) nWarn++;
                    if (expectedRefs.size() < 8) expectedRefs.add(n.id());
                }
            }
            int rank = (warn > 0) ? 2 : ((caut > 0 || crit > 0) ? 1 : 0);
            String expectedVerdict = rank == 2 ? "RED" : (rank == 1 ? "AMBER" : "GREEN");

            assertThat(actual.verdict()).as("extreme case %d (mode=%d)", i, mode).isEqualTo(expectedVerdict);
            assertThat(actual.trafficSection().get("warningCount")).as("case %d warn", i).isEqualTo(warn);
            assertThat(actual.trafficSection().get("cautionCount")).as("case %d caut", i).isEqualTo(caut);
            Map<String, Object> nearest = (Map<String, Object>) actual.trafficSection().get("nearest");
            if (bestCallsign == null) {
                assertThat(nearest).as("case %d nearest", i).isNull();
            } else {
                assertThat(nearest.get("callsign")).as("case %d nearest cs", i).isEqualTo(bestCallsign);
                assertThat(nearest.get("distanceNm")).isEqualTo(Math.round(bestNm * 100.0) / 100.0);
            }
            assertThat(actual.notamSection().get("relevantCount")).as("case %d rel", i).isEqualTo(rel);
            assertThat(actual.notamSection().get("criticalCount")).isEqualTo(crit);
            assertThat(actual.notamSection().get("warningCount")).isEqualTo(nWarn);
            List<Map<String, Object>> items = (List<Map<String, Object>>) actual.notamSection().get("items");
            assertThat(items).extracting(m -> (String) m.get("ref")).containsExactlyElementsOf(expectedRefs);
        }
    }

    private static double haversineNm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return (EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)))) / METERS_PER_NM;
    }
}
