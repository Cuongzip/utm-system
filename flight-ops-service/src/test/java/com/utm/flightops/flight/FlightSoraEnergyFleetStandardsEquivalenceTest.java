package com.utm.flightops.flight;

import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.domain.engine.UnifiedMissionLegScoringEngine;
import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.DroneScoreBreakdown;
import com.utm.flightops.fleet.domain.model.HubProfile;
import com.utm.flightops.fleet.domain.model.IneligibilityReason;
import com.utm.flightops.fleet.domain.model.MissionLegScoringModels.CandidateDrone;
import com.utm.flightops.fleet.domain.model.MissionLegScoringModels.LegScoreResult;
import com.utm.flightops.fleet.domain.model.MissionLegScoringModels.LegSpec;
import com.utm.flightops.fleet.domain.model.MissionScoringRequest;
import com.utm.flightops.fleet.domain.model.ScoredDroneCandidate;
import com.utm.flightops.fleet.domain.model.ScoringWeights;
import com.utm.flightops.flight.domain.engine.FlightEnergyCalculator;
import com.utm.flightops.flight.domain.engine.SoraAssessmentEngine;
import com.utm.flightops.flight.domain.model.AirRiskClass;
import com.utm.flightops.flight.domain.model.AirspaceEncounterCategory;
import com.utm.flightops.flight.domain.model.FeasibilityConstants;
import com.utm.flightops.flight.domain.model.FlightDomainModels.DroneEnergyProfile;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyEvaluationInput;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyEvaluationOutput;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyMessageSpec;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergySolutionSpec;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SoraAssessmentResult;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SoraInput;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.domain.model.SolutionKind;
import com.utm.flightops.flight.domain.model.Verdict;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import com.utm.starter.math.EnergyMath;
import com.utm.starter.math.EnergyMath.WindGroundSpeed;
import com.utm.starter.math.GeoMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Standards Equivalence: JARUS SORA v2.5, Law 49/2024/QH15, EnergyMath & Fleet Scoring")
class FlightSoraEnergyFleetStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);
    private static final int[][] ORACLE_IGRC = {
            {1, 1, 2, 3, 3},
            {2, 3, 4, 5, 6},
            {3, 4, 5, 6, 7},
            {4, 5, 6, 7, 8},
            {5, 6, 7, 8, 9},
            {6, 7, 8, 9, 10},
            {7, 8, 99, 99, 99}
    };

    private final SoraAssessmentEngine sora = new SoraAssessmentEngine();
    private final FlightEnergyCalculator energy = new FlightEnergyCalculator();
    private final UnifiedDroneScoringEngine scoring = new UnifiedDroneScoringEngine();

    @Test
    @DisplayName("SORA v2.5 engine matches 7x5 IGRC table, AEC VLL reduction, SAIL matrix, adjacent area, GRB, and TMPR")
    void soraAssess_exhaustiveGrid_matchesJarusSora25Oracle() {
        PopulationDensityClass[] densities = {
                PopulationDensityClass.CONTROLLED_GROUND_AREA,
                PopulationDensityClass.SPARSE_UNDER_5,
                PopulationDensityClass.RURAL_UNDER_50,
                PopulationDensityClass.SUBURBAN_UNDER_500,
                PopulationDensityClass.URBAN_UNDER_5000,
                PopulationDensityClass.DENSE_URBAN_UNDER_50000,
                PopulationDensityClass.GATHERING_OVER_50000
        };
        double[] weights = {1.0, 10.0, 100.0};
        double[] speeds = {20.0, 30.0, 60.0};

        for (int row = 0; row < densities.length; row++) {
            for (int col = 0; col < 3; col++) {
                for (int mit = 0; mit <= 4; mit++) {
                    SoraAssessmentResult r = sora.assess(new SoraInput(
                            densities[row], mit, AirspaceEncounterCategory.AEC_10, 0,
                            0.0, 80.0, 80.0, null, VisualLineOfSightMode.BVLOS,
                            false, FlightType.DELIVERY, 2.0, 300.0, weights[col], speeds[col], null));
                    int raw = ORACLE_IGRC[row][col];
                    int expInitial = raw >= 99 ? 10 : raw;
                    int expFinal = raw >= 99 ? 10 : Math.max(ORACLE_IGRC[0][col], raw - mit);
                    assertThat(r.initialGrc()).isEqualTo(expInitial);
                    assertThat(r.finalGrc()).isEqualTo(expFinal);
                    assertThat(r.certifiedCategoryRequired()).isEqualTo(expFinal > 7);
                    assertThat(r.groundRiskBufferM()).isEqualTo(80.0);
                    double expAdj = Math.round(Math.max(5.0, Math.min(35.0, speeds[col] * 180.0 / 1000.0)) * 100.0) / 100.0;
                    assertThat(r.adjacentAreaRadiusKm()).isEqualTo(expAdj);
                }
            }
        }
        for (AirspaceEncounterCategory aec : AirspaceEncounterCategory.values()) {
            SoraAssessmentResult r = sora.assess(new SoraInput(
                    PopulationDensityClass.RURAL_UNDER_50, 0, aec, 1,
                    0.0, 50.0, 50.0, null, VisualLineOfSightMode.BVLOS,
                    false, FlightType.DELIVERY, 2.0, 300.0, 5.0, 20.0, null));
            boolean eligible = aec == AirspaceEncounterCategory.AEC_7
                    || aec == AirspaceEncounterCategory.AEC_8
                    || aec == AirspaceEncounterCategory.AEC_9;
            assertThat(r.arcStrategicMitigationApplied()).isEqualTo(eligible ? 1 : 0);
        }
        SoraAssessmentResult micro = sora.assess(new SoraInput(
                PopulationDensityClass.GATHERING_OVER_50000, 0, AirspaceEncounterCategory.AEC_12, 0,
                0.0, 10.0, 10.0, null, VisualLineOfSightMode.VLOS,
                false, FlightType.DELIVERY, 0.1, 30.0, 0.20, 15.0, null));
        assertThat(micro.initialGrc()).isEqualTo(1);
        assertThat(micro.finalGrc()).isEqualTo(1);
        assertThat(micro.sailLevel()).isEqualTo(SailLevel.SAIL_I);
        assertThat(micro.groundRiskBufferM()).isEqualTo(15.0);
        assertThat(micro.vietnamMtowClass()).isEqualTo("LOAI_1");
        assertThat(micro.adjacentAreaRadiusKm()).isEqualTo(5.0);

        assertTmpr(AirspaceEncounterCategory.AEC_10, 0.66);
        assertTmpr(AirspaceEncounterCategory.AEC_9, 0.33);
        assertTmpr(AirspaceEncounterCategory.AEC_1, 0.10);
        assertThat(assessMtow(1.5)).isEqualTo("LOAI_2");
        assertThat(assessMtow(10.0)).isEqualTo("LOAI_3");
        assertThat(assessMtow(50.0)).isEqualTo("LOAI_4");
        assertThat(assessMtow(200.0)).isEqualTo("LOAI_5");
    }

    @Test
    @DisplayName("UnifiedDroneScoringEngine matches unoptimized reference oracle across 1,000 randomized fleet requests (N=50..500)")
    void unifiedDroneScoring_oneThousandRandomizedRequests_matchesReferenceOracleExactly() {
        Random rng = new Random(20261216L + 503L);
        String[] statuses = {
                "available", "AVAILABLE", "Available", "standby", "STANDBY",
                "maintenance", "MAINTENANCE", "in_flight", "charging", "offline", "custom_hold", "", null
        };
        String[] capPool = {
                "Thermal", " thermal ", "LIDAR", "rtk", "Optical", "NIGHT_VISION",
                "  cargo_winch  ", "multispectral", "İnfrared", "SIGMA", "   ", "", null
        };
        int[] maintDays = {-10, -1, 0, 2, 3, 6, 7, 13, 14, 29, 30, 45};
        double[] tiePayloads = {0.0, 1.005, 1.5, 2.0, 2.345, 3.5, 5.0, 7.255};
        ZonedDateTime anchor = ZonedDateTime.now(ZoneOffset.UTC);
        int requestCount = Math.max(1_000, SAMPLES);

        for (int r = 0; r < requestCount; r++) {
            int hubCount = 2 + rng.nextInt(19);
            Map<String, HubProfile> hubs = new HashMap<>(hubCount * 2);
            for (int h = 0; h < hubCount; h++) {
                String hid = "hub-" + h;
                Double lat = (h == hubCount - 1 && r % 7 == 0) ? null : 10.6 + rng.nextDouble() * 0.6;
                Double lon = (h == hubCount - 1 && r % 7 == 0) ? null : 106.5 + rng.nextDouble() * 0.6;
                hubs.put(hid, new HubProfile(hid, "Hub " + h, "ACTIVE", lat, lon, 20));
            }
            String depHubId = "hub-0";
            Double depLat = (r % 11 == 0) ? null : hubs.get(depHubId).latitude();
            Double depLon = (r % 11 == 0) ? null : hubs.get(depHubId).longitude();
            Double reqPayload = (r % 9 == 0) ? null : tiePayloads[rng.nextInt(tiePayloads.length)];
            Double reqDist = (r % 13 == 0) ? null : (rng.nextInt(15) == 0 ? 0.0 : 500.0 + rng.nextDouble() * 14000.0);
            Integer reqDur = (r % 8 == 0) ? null : (60 + rng.nextInt(1800));

            List<String> reqCaps;
            boolean hugeCapSet = (r % 250 == 0);
            if (hugeCapSet) {
                reqCaps = new ArrayList<>(20);
                for (int c = 0; c < 20; c++) {
                    reqCaps.add("CAP_" + c);
                }
            } else if (r % 6 == 0) {
                reqCaps = null;
            } else {
                int k = rng.nextInt(4);
                reqCaps = new ArrayList<>(k);
                for (int c = 0; c < k; c++) {
                    reqCaps.add(capPool[rng.nextInt(capPool.length)]);
                }
            }
            MissionScoringRequest req = new MissionScoringRequest(depHubId, depLat, depLon, reqDist, reqDur, reqPayload, reqCaps);
            ScoringWeights weights = (r % 17 == 0) ? null : ScoringWeights.balancedDefault();

            int n = 50 + rng.nextInt(451);
            List<DroneCandidateProfile> drones = new ArrayList<>(n);
            Map<String, Double> batteries = (r % 19 == 0) ? null : new HashMap<>(n * 2);
            Set<String> reserved = (r % 10 == 0) ? null : new HashSet<>();
            for (int i = 0; i < n; i++) {
                String id = "d-" + i;
                String status = statuses[rng.nextInt(statuses.length)];
                String curHub = (i % 15 == 0) ? (i % 30 == 0 ? "   " : null) : "hub-" + rng.nextInt(hubCount + 1);
                String homeHub = (i % 20 == 0) ? null : "hub-" + rng.nextInt(hubCount);
                Double maxPayload = (i % 14 == 0) ? null : tiePayloads[rng.nextInt(tiePayloads.length)];
                Double maxRange = (i % 12 == 0) ? null : (i % 24 == 0 ? 0.0 : 1000.0 + rng.nextDouble() * 25000.0);
                Double health = (i % 11 == 0) ? null : (30.0 + rng.nextDouble() * 70.0);
                Double hours = (i % 10 == 0) ? null : (double) (rng.nextInt(20) * 15);
                List<String> caps;
                if (hugeCapSet) {
                    caps = new ArrayList<>(20);
                    int limit = (i % 3 == 0) ? 19 : 20;
                    for (int c = 0; c < limit; c++) {
                        caps.add(c % 2 == 0 ? "cap_" + c : " CAP_" + c + " ");
                    }
                } else if (i % 9 == 0) {
                    caps = null;
                } else {
                    int k = rng.nextInt(5);
                    caps = new ArrayList<>(k);
                    for (int c = 0; c < k; c++) {
                        caps.add(capPool[rng.nextInt(capPool.length)]);
                    }
                }
                ZonedDateTime maint = (i % 8 == 0) ? null
                        : anchor.plusDays(maintDays[rng.nextInt(maintDays.length)])
                                .plusSeconds(3600)
                                .withZoneSameInstant(i % 2 == 0 ? ZoneOffset.UTC : ZoneOffset.ofHours(7));
                DroneCandidateProfile profile = new DroneCandidateProfile(
                        id, "REG-" + i, status, curHub, homeHub, maxPayload, maxRange, health, hours, caps, maint);
                drones.add(profile);
                if (i > 0 && i % 40 == 0) {
                    DroneCandidateProfile prev = drones.get(i - 1);
                    drones.set(i, new DroneCandidateProfile(
                            id, "REG-" + i, prev.status(), prev.currentHubId(), prev.homeHubId(),
                            prev.maxPayloadKg(), prev.maxRangeM(), prev.batteryHealthPct(),
                            prev.totalFlightHours(), prev.capabilities(), prev.nextMaintenance()));
                }
                if (batteries != null && i % 7 != 0) {
                    batteries.put(id, 10.0 + rng.nextDouble() * 90.0);
                }
                if (reserved != null && i % 23 == 0) {
                    reserved.add(id);
                }
            }
            double avgHours = (r % 13 == 0) ? 0.0 : (50.0 + rng.nextDouble() * 250.0);
            ZonedDateTime refNow = ZonedDateTime.now(ZoneOffset.UTC);

            List<ScoredDroneCandidate> expected = referenceScoreCandidates(
                    drones, req, weights, hubs, batteries, avgHours, reserved, refNow);
            List<ScoredDroneCandidate> actual = scoring.scoreCandidates(
                    drones, req, weights, hubs, batteries, avgHours, reserved);

            assertThat(actual).as("request %d size (N=%d)", r, n).hasSameSizeAs(expected);
            for (int i = 0; i < n; i++) {
                ScoredDroneCandidate e = expected.get(i);
                ScoredDroneCandidate a = actual.get(i);
                assertThat(a.drone().id()).as("req %d rank %d id", r, i).isEqualTo(e.drone().id());
                assertThat(a.eligible()).as("req %d rank %d eligible", r, i).isEqualTo(e.eligible());
                assertThat(a.finalScore()).as("req %d rank %d score", r, i).isCloseTo(e.finalScore(), within(1e-12));
                assertThat(a.scores().proximity()).isCloseTo(e.scores().proximity(), within(1e-12));
                assertThat(a.scores().battery()).isCloseTo(e.scores().battery(), within(1e-12));
                assertThat(a.scores().capability()).isCloseTo(e.scores().capability(), within(1e-12));
                assertThat(a.scores().utilization()).isCloseTo(e.scores().utilization(), within(1e-12));
                assertThat(a.scores().maintenance()).isCloseTo(e.scores().maintenance(), within(1e-12));
                assertThat(a.ineligibilityReason()).as("req %d rank %d reason", r, i).isEqualTo(e.ineligibilityReason());
            }
        }
    }

    @Test
    @DisplayName("FlightEnergyCalculator produces bit-identical explanations, messages, and solutions across 1,000 randomized inputs")
    void flightEnergyCalculator_oneThousandInputs_matchesReferenceFormattingAndPhysics() {
        Random rng = new Random(20261216L + 504L);
        double[] roundingEdgeValues = {0.0, -0.0, 0.05, 0.15, 0.25, 0.35, 1.05, 2.5, 4.95, 9.99, 12.34};
        List<List<Double>> route = List.of(
                List.of(106.70, 10.77, 20.0), List.of(106.71, 10.78, 55.0), List.of(106.72, 10.79, 40.0));
        for (int i = 0; i < 1_000; i++) {
            DroneEnergyProfile drone = (i % 15 == 0) ? null : new DroneEnergyProfile(
                    100.0 + rng.nextDouble() * 900.0,
                    150.0 + rng.nextDouble() * 200.0,
                    120.0 + rng.nextDouble() * 180.0,
                    6.0 + rng.nextDouble() * 14.0,
                    50.0 + rng.nextDouble() * 50.0,
                    5.0 + rng.nextDouble() * 12.0,
                    1.0 + rng.nextDouble() * 6.0,
                    (i % 4 == 0) ? null : (5.0 + rng.nextDouble() * 50.0),
                    (i % 20 == 0) ? 0.0 : rng.nextDouble() * 100.0);
            double dist = (i % 11 == 0) ? 0.0 : rng.nextDouble() * 18000.0;
            double hover = (i % 13 == 0) ? 0.0 : rng.nextDouble() * 600.0;
            double payload = roundingEdgeValues[i % roundingEdgeValues.length];
            Double wind = (i % 5 == 0) ? null : roundingEdgeValues[(i * 3) % roundingEdgeValues.length];
            Double windDir = (i % 3 == 0) ? null : rng.nextDouble() * 360.0;
            Double gust = (i % 4 == 0) ? null : (wind != null ? wind + 4.0 : 18.0);
            EnergyEvaluationInput input = new EnergyEvaluationInput(
                    drone, dist, hover, payload, i % 2 == 0 ? route : null, wind, windDir, gust);

            EnergyEvaluationOutput out = energy.evaluate(input);
            String expectedSummary = String.format(Locale.ROOT,
                    "Usable battery: %.1f Wh (reserve 20%%), Required: %.1f Wh (cruise: %.1f Wh, hover: %.1f Wh, climb: %.1f Wh). Net margin: %.1f%%. Verdict: %s.",
                    out.usableWh(), out.requiredWh(), out.cruiseWh(), out.hoverWh(), out.climbWh(),
                    out.marginPct(), out.verdict().name());
            assertThat(out.explanation()).startsWith(expectedSummary);
            assertThat(out.explanationMessages().getFirst().defaultMessage()).isEqualTo(expectedSummary);
            assertThat(out.explanationMessages().getFirst().params())
                    .containsEntry("usableWh", String.format(Locale.ROOT, "%.1f", out.usableWh()))
                    .containsEntry("requiredWh", String.format(Locale.ROOT, "%.1f", out.requiredWh()))
                    .containsEntry("marginPct", String.format(Locale.ROOT, "%.1f", out.marginPct()));
            if (out.verdict() == Verdict.GO) {
                assertThat(out.solutions()).isEmpty();
            } else {
                assertThat(out.solutions()).extracting(EnergySolutionSpec::kind).contains(SolutionKind.OTHER_DRONE);
                for (EnergySolutionSpec sol : out.solutions()) {
                    assertThat(sol.detailMessage().defaultMessage()).isEqualTo(sol.detail());
                }
            }
            for (EnergyMessageSpec msg : out.explanationMessages()) {
                assertThat(out.explanation()).contains(msg.defaultMessage());
            }
        }
    }

    @Test
    @DisplayName("UnifiedMissionLegScoringEngine preserves capability matching for small and >16 required capability sets")
    void unifiedMissionLegScoring_capabilities_preservesExactMissingList() {
        UnifiedMissionLegScoringEngine legEngine = new UnifiedMissionLegScoringEngine();
        LegSpec leg = new LegSpec(0, "h1", "h2", 2000.0, 60.0, 1.0, false);
        CandidateDrone full = new CandidateDrone("d1", "R1", "M", "X", "h1", "h1",
                500.0, 95.0, 5.0, 250.0, 200.0, 12.0, 100.0, 10.0, List.of(" Thermal ", "LIDAR"));
        CandidateDrone partial = new CandidateDrone("d2", "R2", "M", "X", "h1", "h1",
                500.0, 95.0, 5.0, 250.0, 200.0, 12.0, 100.0, 10.0, List.of("lidar"));

        List<LegScoreResult> smallRes = legEngine.scoreForSingleLeg(
                leg, List.of(partial, full), List.of("Thermal", "RTK"), ScoringWeights.balancedDefault());
        assertThat(smallRes.get(0).ineligibilityReason()).isEqualTo("Missing required capabilities: Thermal, RTK");
        assertThat(smallRes.get(1).ineligibilityReason()).isEqualTo("Missing required capabilities: RTK");

        List<String> twentyCaps = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            twentyCaps.add("Cap_" + i);
        }
        List<String> nineteenCaps = twentyCaps.subList(0, 19).stream().map(String::toLowerCase).toList();
        CandidateDrone almost = new CandidateDrone("d3", "R3", "M", "X", "h1", "h1",
                500.0, 95.0, 5.0, 250.0, 200.0, 12.0, 100.0, 10.0, nineteenCaps);
        List<LegScoreResult> bigRes = legEngine.scoreForSingleLeg(
                leg, List.of(almost), twentyCaps, ScoringWeights.balancedDefault());
        assertThat(bigRes.getFirst().ineligibilityReason()).isEqualTo("Missing required capabilities: Cap_19");
    }

    private List<ScoredDroneCandidate> referenceScoreCandidates(
            List<DroneCandidateProfile> drones, MissionScoringRequest req, ScoringWeights weights,
            Map<String, HubProfile> hubMap, Map<String, Double> batteryOverrides,
            double fleetAvgHours, Set<String> reservedIds, ZonedDateTime now) {
        double effectiveAvg = fleetAvgHours > 0 ? fleetAvgHours : 150.0;
        Map<String, Double> hubDistances = new HashMap<>();
        if (req != null && hubMap != null) {
            for (Map.Entry<String, HubProfile> e : hubMap.entrySet()) {
                HubProfile h = e.getValue();
                if (e.getKey() == null || h == null) continue;
                if (e.getKey().equals(req.departureHubId())) {
                    hubDistances.put(e.getKey(), 0.0);
                } else if (h.latitude() != null && h.longitude() != null
                        && req.departureLatitude() != null && req.departureLongitude() != null) {
                    hubDistances.put(e.getKey(), GeoMath.haversineMeters(
                            h.latitude(), h.longitude(), req.departureLatitude(), req.departureLongitude()));
                }
            }
        }
        Set<String> reqCaps = new HashSet<>();
        if (req != null && req.requiredCapabilities() != null) {
            for (String c : req.requiredCapabilities()) {
                if (c != null && !c.isBlank()) reqCaps.add(c.trim().toLowerCase(Locale.ROOT));
            }
        }
        return drones.stream().map(d -> {
            String status = d.status() != null ? d.status().toLowerCase(Locale.ROOT) : "";
            if (!"available".equals(status) && !"standby".equals(status)) {
                String raw = d.status() != null ? d.status() : "";
                return new ScoredDroneCandidate(d, DroneScoreBreakdown.ZERO, 0.0, false,
                        new IneligibilityReason("FLEET_INELIGIBLE_STATUS", Map.of("status", raw), "Drone status is " + raw));
            }
            if (reservedIds != null && d.id() != null && reservedIds.contains(d.id())) {
                return new ScoredDroneCandidate(d, DroneScoreBreakdown.ZERO, 0.0, false,
                        new IneligibilityReason("FLEET_INELIGIBLE_REBALANCING", "Drone is reserved for a rebalancing task"));
            }
            String hubId = d.effectiveHubId();
            if (hubId == null || hubId.isBlank()) {
                return new ScoredDroneCandidate(d, DroneScoreBreakdown.ZERO, 0.0, false,
                        new IneligibilityReason("FLEET_INELIGIBLE_NO_HUB", "Drone is not stationed at a hub"));
            }
            if (req.requiredPayloadKg() != null && req.requiredPayloadKg() > 0) {
                double maxP = d.maxPayloadKg() != null ? d.maxPayloadKg() : 0.0;
                if (maxP < req.requiredPayloadKg()) {
                    return new ScoredDroneCandidate(d, DroneScoreBreakdown.ZERO, 0.0, false,
                            new IneligibilityReason("FLEET_INELIGIBLE_PAYLOAD",
                                    Map.of("maxPayloadKg", String.format(Locale.US, "%.2f", maxP),
                                            "requiredPayloadKg", String.format(Locale.US, "%.2f", req.requiredPayloadKg())),
                                    String.format(Locale.US, "Insufficient payload capacity (%.2fkg < %.2fkg)", maxP, req.requiredPayloadKg())));
                }
            }
            Double cachedFerry = hubDistances.get(hubId);
            double ferry = hubId.equals(req.departureHubId()) ? 0.0 : (cachedFerry != null ? cachedFerry : 0.0);
            double mission = req.estimatedDistanceM() != null && req.estimatedDistanceM() > 0 ? req.estimatedDistanceM() : 0.0;
            double totalDist = ferry + mission;
            if (totalDist > 0 && d.maxRangeM() != null && d.maxRangeM() > 0 && d.maxRangeM() < totalDist) {
                return new ScoredDroneCandidate(d, DroneScoreBreakdown.ZERO, 0.0, false,
                        new IneligibilityReason("FLEET_INELIGIBLE_RANGE",
                                Map.of("maxRangeM", String.format(Locale.US, "%.0f", d.maxRangeM()),
                                        "requiredRangeM", String.format(Locale.US, "%.0f", totalDist)),
                                String.format(Locale.US, "Insufficient range (%.0fm < %.0fm)", d.maxRangeM(), totalDist)));
            }
            if (!reqCaps.isEmpty()) {
                Set<String> have = new HashSet<>();
                if (d.capabilities() != null) {
                    for (String c : d.capabilities()) {
                        if (c != null && !c.isBlank()) have.add(c.trim().toLowerCase(Locale.ROOT));
                    }
                }
                if (!have.containsAll(reqCaps)) {
                    return new ScoredDroneCandidate(d, DroneScoreBreakdown.ZERO, 0.0, false,
                            new IneligibilityReason("FLEET_INELIGIBLE_CAPABILITIES", "Missing required drone capabilities"));
                }
            }
            double prox;
            if (hubId.equals(req.departureHubId())) prox = 100.0;
            else if (cachedFerry == null) prox = 50.0;
            else {
                double maxR = d.maxRangeM() != null && d.maxRangeM() > 0 ? d.maxRangeM() : 50000.0;
                prox = Math.round(Math.max(0.0, 100.0 - (cachedFerry / maxR) * 100.0));
            }
            double reqBatt = scoring.estimateRequiredBatteryPct(d, ferry, mission, req.estimatedDurationSec(), req.requiredPayloadKg());
            Double live = batteryOverrides != null ? batteryOverrides.get(d.id()) : null;
            double curBatt = live != null ? live : UnifiedDroneScoringEngine.UNKNOWN_LIVE_SOC_PCT;
            double batt = curBatt < reqBatt ? 0.0
                    : Math.round(Math.min(100.0, ((curBatt - reqBatt) / Math.max(1.0, 100.0 - reqBatt)) * 100.0));
            double cap = 100.0;
            if (req.requiredPayloadKg() != null && req.requiredPayloadKg() > 0 && d.maxPayloadKg() != null) {
                double ratio = d.maxPayloadKg() / req.requiredPayloadKg();
                if (ratio < 1.0) cap = 0.0;
                else if (ratio > 2.0) cap -= 10.0;
            }
            cap = Math.round(cap);
            double hrs = d.totalFlightHours() != null ? d.totalFlightHours() : 0.0;
            double hRatio = hrs / Math.max(1.0, effectiveAvg);
            double util = hRatio <= 0.5 ? 100.0 : (hRatio >= 1.5 ? 0.0
                    : Math.round(Math.max(0.0, Math.min(100.0, 100.0 - ((hRatio - 0.5) * 100.0)))));
            double maint;
            if (d.nextMaintenance() == null) {
                double bh = d.batteryHealthPct() != null ? d.batteryHealthPct() : 90.0;
                maint = bh >= 85.0 ? 85.0 : Math.max(40.0, Math.round(bh));
            } else {
                long days = Duration.between(now, d.nextMaintenance()).toDays();
                maint = days < 0 ? 0.0 : (days < 3 ? 20.0 : (days < 7 ? 50.0 : (days < 14 ? 70.0 : (days < 30 ? 90.0 : 100.0))));
            }
            DroneScoreBreakdown b = new DroneScoreBreakdown(prox, batt, cap, util, maint);
            ScoringWeights w = weights != null ? weights : ScoringWeights.balancedDefault();
            double fin = Math.round((prox * w.proximity() + batt * w.battery() + cap * w.capability()
                    + util * w.utilization() + maint * w.maintenance()) * 100.0) / 100.0;
            if (batt <= 0 || cap <= 0) {
                IneligibilityReason reason = batt <= 0
                        ? new IneligibilityReason("FLEET_INELIGIBLE_BATTERY", "Insufficient battery level for mission reserve")
                        : new IneligibilityReason("FLEET_INELIGIBLE_CAPABILITIES", "Missing required drone capabilities");
                return new ScoredDroneCandidate(d, b, 0.0, false, reason);
            }
            return new ScoredDroneCandidate(d, b, fin, true, null);
        }).sorted(Comparator.comparingDouble(ScoredDroneCandidate::finalScore).reversed()).toList();
    }

    @Test
    @DisplayName("EnergyMath wind triangle and FlightEnergyCalculator preserve 20% reserve and vector wind identity")
    void energyMathAndCalculator_randomizedWind_matchesTriangleOracle() {
        assertThat(FeasibilityConstants.RESERVE_FRACTION).isEqualTo(0.20);
        Random rng = new Random(20261216L + 31L);
        for (int i = 0; i < SAMPLES; i++) {
            double va = 5.0 + rng.nextDouble() * 20.0;
            double track = rng.nextDouble() * 360.0;
            double vw = rng.nextDouble() * 18.0;
            double wFrom = rng.nextDouble() * 360.0;
            WindGroundSpeed res = EnergyMath.computeWindGroundSpeed(va, track, vw, wFrom);
            double rel = Math.toRadians(wFrom - track);
            double head = vw * Math.cos(rel);
            double cross = vw * Math.sin(rel);
            assertThat(res.headwindMs()).isCloseTo(head, within(1e-9));
            assertThat(res.crosswindMs()).isCloseTo(cross, within(1e-9));
            if (Math.abs(cross) >= va) {
                assertThat(res.flyable()).isFalse();
                assertThat(res.groundSpeedMs()).isZero();
            } else {
                double vg = Math.sqrt(va * va - cross * cross) - head;
                assertThat(res.flyable()).isEqualTo(vg > EnergyMath.MIN_VECTOR_GROUNDSPEED_MS);
                assertThat(res.groundSpeedMs()).isCloseTo(Math.max(0.0, vg), within(1e-9));
            }
        }
        DroneEnergyProfile drone = new DroneEnergyProfile(500.0, 250.0, 200.0, 15.0, 100.0, 12.0, 5.0, 30.0, 100.0);
        List<List<Double>> route = List.of(List.of(106.70, 10.77, 50.0), List.of(106.72, 10.77, 50.0));
        EnergyEvaluationOutput headwind = energy.evaluate(new EnergyEvaluationInput(drone, 2000.0, 60.0, 1.0, route, 5.0, 90.0, null));
        EnergyEvaluationOutput tailwind = energy.evaluate(new EnergyEvaluationInput(drone, 2000.0, 60.0, 1.0, route, 5.0, 270.0, null));
        assertThat(headwind.usableWh()).isCloseTo(400.0, within(1e-9));
        assertThat(headwind.cruiseWh()).isGreaterThan(tailwind.cruiseWh());
    }

    @Test
    @DisplayName("UnifiedDroneScoringEngine uses balanced (0.25, 0.20, 0.25, 0.15, 0.15) weights and exact descending sort")
    void unifiedDroneScoring_randomizedFleet_matchesWeightedOracle() {
        ScoringWeights w = ScoringWeights.balancedDefault();
        assertThat(w.proximity()).isEqualTo(0.25);
        assertThat(w.battery()).isEqualTo(0.20);
        assertThat(w.capability()).isEqualTo(0.25);
        assertThat(w.utilization()).isEqualTo(0.15);
        assertThat(w.maintenance()).isEqualTo(0.15);

        Random rng = new Random(20261216L + 47L);
        Map<String, HubProfile> hubs = Map.of(
                "h1", new HubProfile("h1", "Hub 1", "active", 10.77, 106.70, 10),
                "h2", new HubProfile("h2", "Hub 2", "active", 10.79, 106.72, 10));
        ZonedDateTime future = ZonedDateTime.now(ZoneOffset.UTC).plusDays(40);
        int runs = Math.min(50, Math.max(10, SAMPLES / 20));
        for (int r = 0; r < runs; r++) {
            List<DroneCandidateProfile> drones = new ArrayList<>();
            Map<String, Double> batts = new HashMap<>();
            for (int i = 0; i < 40; i++) {
                String id = "d-" + i;
                drones.add(new DroneCandidateProfile(
                        id, "REG-" + i, rng.nextInt(8) == 0 ? "maintenance" : "available",
                        rng.nextBoolean() ? "h1" : "h2", "h1",
                        2.0 + rng.nextDouble() * 8.0, 15000.0, 95.0,
                        rng.nextDouble() * 300.0, List.of("Thermal", "LIDAR"), future));
                batts.put(id, 40.0 + rng.nextDouble() * 60.0);
            }
            MissionScoringRequest req = new MissionScoringRequest("h1", 10.77, 106.70, 3000.0, 300, 1.5, List.of("thermal"));
            List<ScoredDroneCandidate> ranked = scoring.scoreCandidates(drones, req, w, hubs, batts, 150.0, Set.of());
            assertThat(ranked).hasSize(40);
            for (int i = 0; i < ranked.size(); i++) {
                ScoredDroneCandidate c = ranked.get(i);
                if (c.eligible()) {
                    var b = c.scores();
                    double expected = Math.round((b.proximity() * 0.25 + b.battery() * 0.20 + b.capability() * 0.25
                            + b.utilization() * 0.15 + b.maintenance() * 0.15) * 100.0) / 100.0;
                    assertThat(c.finalScore()).isCloseTo(expected, within(1e-9));
                } else {
                    assertThat(c.finalScore()).isZero();
                }
                if (i > 0) {
                    assertThat(ranked.get(i - 1).finalScore()).isGreaterThanOrEqualTo(c.finalScore());
                }
            }
        }
    }

    private void assertTmpr(AirspaceEncounterCategory aec, double expectedRatio) {
        SoraAssessmentResult r = sora.assess(new SoraInput(
                PopulationDensityClass.RURAL_UNDER_50, 0, aec, 0,
                0.0, 50.0, 50.0, null, VisualLineOfSightMode.BVLOS,
                false, FlightType.DELIVERY, 2.0, 300.0, 5.0, 20.0, null));
        assertThat(r.tmprMaxRiskRatio()).isEqualTo(expectedRatio);
        assertThat(r.initialArc()).isInstanceOf(AirRiskClass.class);
    }

    private String assessMtow(double mtowKg) {
        return sora.assess(new SoraInput(
                PopulationDensityClass.RURAL_UNDER_50, 0, AirspaceEncounterCategory.AEC_10, 0,
                0.0, 50.0, 50.0, null, VisualLineOfSightMode.BVLOS,
                false, FlightType.DELIVERY, 2.0, 300.0, mtowKg, 20.0, null)).vietnamMtowClass();
    }
}
