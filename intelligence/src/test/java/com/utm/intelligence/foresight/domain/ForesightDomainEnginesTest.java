package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.ai.domain.BriefingDomainModels.AirspacePathCheck;
import com.utm.intelligence.ai.domain.BriefingDomainModels.BriefingEvaluation;
import com.utm.intelligence.ai.domain.BriefingDomainModels.BriefingPoint;
import com.utm.intelligence.ai.domain.BriefingDomainModels.NotamNotice;
import com.utm.intelligence.ai.domain.BriefingDomainModels.WeatherSnapshot;
import com.utm.intelligence.ai.domain.BriefingRiskEvaluator;
import com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator.WeightProfile;
import com.utm.intelligence.foresight.domain.model.BaselineTrajectoryCache;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ConflictSummary;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.TrajectoryProjectionResult;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.VerifiedCandidate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: Pure-Java Foresight & Briefing Domain Engines")
class ForesightDomainEnginesTest {

    @Test
    @DisplayName("Trajectory4DProjector and TacticalDeconflictionSolver detect and resolve converging pair without Spring")
    void projectorAndSolver_convergingPair_detectsAndResolvesConflict() {
        DynamicUncertaintyModel um = DynamicUncertaintyModel.defaultModel();
        MultiObjectiveCostEvaluator ce = new MultiObjectiveCostEvaluator();
        AltitudeReturnForecastPolicy returnPolicy = new AltitudeReturnForecastPolicy(um);
        HorizontalCpaEstimator cpaEstimator = new HorizontalCpaEstimator(um);
        Trajectory4DProjector projector = new Trajectory4DProjector(um, returnPolicy);
        CandidateDeltaEvaluator deltaEvaluator = new CandidateDeltaEvaluator(um, projector);
        LateralBypassPlanner bypassPlanner = new LateralBypassPlanner(new LocalAStarPathfinder());
        TacticalDeconflictionSolver solver = new TacticalDeconflictionSolver(ce, cpaEstimator, deltaEvaluator, bypassPlanner);
        ForesightRiskScorer scorer = new ForesightRiskScorer(um, ce);

        AgentState eastbound = new AgentState(
                new ForesightAgent("flight:east", "drone", "FL-E", 10.7750, 106.6950, 100.0, 90.0, 15.0, 0.0),
                100.0, 0, 90.0, 15.0, List.of(new GeoPoint(10.7750, 106.7200)));
        AgentState northbound = new AgentState(
                new ForesightAgent("flight:north", "drone", "FL-N", 10.7660, 106.7050, 100.0, 0.0, 15.0, 0.0),
                100.0, 0, 0.0, 15.0, List.of(new GeoPoint(10.7850, 106.7050)));
        List<AgentState> states = List.of(eastbound, northbound);

        TrajectoryProjectionResult projection = projector.project(states, 300, 5, true, true, true, List.of(), 0L);
        assertThat(projection.conflicts()).hasSize(1);

        ConflictSummary conflict = projection.conflicts().getFirst();
        ForesightRiskScorer.TargetSelection selection = scorer.selectTargetAndSera(
                conflict.primaryId(), conflict.secondaryId(), eastbound, northbound, Set.of());
        assertThat(selection.chosenTargetId()).isNotBlank();

        BaselineTrajectoryCache baseline = deltaEvaluator.buildBaselineTrajectoryCache(states, 300, 5, List.of());
        AgentState target = selection.chosenTargetId().equals("flight:east") ? eastbound : northbound;
        AgentState partner = target == eastbound ? northbound : eastbound;

        VerifiedCandidate altCandidate = solver.buildVerifiedAltitudeCandidate(
                conflict, baseline, new HashMap<>(), true, target, partner,
                conflict.primaryId(), conflict.secondaryId(), selection.chosenTargetId(),
                150.0, 30.0, WeightProfile.BALANCED);
        assertThat(altCandidate.clearedAll()).isTrue();
        assertThat(altCandidate.option().kind()).isEqualTo("altitude");
        assertThat(altCandidate.option().altitudeDeltaM()).isNotNull();
    }

    @Test
    @DisplayName("BriefingRiskEvaluator scores RED NO_GO when airspace check reports violations")
    void briefingRiskEvaluator_withAirspaceViolation_returnsRedNoGo() {
        BriefingRiskEvaluator evaluator = new BriefingRiskEvaluator();
        List<BriefingPoint> route = evaluator.extractRoutePoints(null, 10.77, 106.70, 10.80, 106.72, 90.0);
        assertThat(route).hasSize(2);

        BriefingEvaluation evaluation = evaluator.evaluate(
                route,
                90.0,
                new WeatherSnapshot("GO", "VFR", 5.0, "VVTS", List.of()),
                new AirspacePathCheck(false, List.of(java.util.Map.of(
                        "zoneCode", "NFZ-01",
                        "zoneType", "no_fly_zone",
                        "severity", "critical"))),
                List.of(),
                List.of(new NotamNotice(
                        "A001", "NFZ", "WARNING", "A", "Restricted zone active",
                        null, false, 0, 10.78, 106.71, 2.0)));

        var assessment = evaluator.buildDeterministicAssessment(
                "FL-TEST-01",
                evaluation.verdict(),
                evaluation.weatherSection(),
                evaluation.airspaceSection(),
                evaluation.trafficSection());

        assertThat(evaluation.verdict()).isEqualTo("RED");
        assertThat(assessment.decision()).isEqualTo("NO_GO");
        assertThat(assessment.blockingReasons()).isNotEmpty();
    }
}
