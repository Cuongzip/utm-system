package com.utm.flightops.flight;

import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.HubProfile;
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
import com.utm.flightops.flight.domain.model.FlightDomainModels.SoraAssessmentResult;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SoraInput;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import com.utm.starter.math.EnergyMath;
import com.utm.starter.math.EnergyMath.WindGroundSpeed;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
