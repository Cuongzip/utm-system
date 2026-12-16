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

    private static double haversineNm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return (EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)))) / METERS_PER_NM;
    }
}
