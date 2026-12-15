package com.utm.intelligence.ai.domain;

import com.utm.intelligence.ai.domain.BriefingDomainModels.AirspacePathCheck;
import com.utm.intelligence.ai.domain.BriefingDomainModels.BriefingEvaluation;
import com.utm.intelligence.ai.domain.BriefingDomainModels.BriefingPoint;
import com.utm.intelligence.ai.domain.BriefingDomainModels.NotamNotice;
import com.utm.intelligence.ai.domain.BriefingDomainModels.WeatherSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: Pure-Java Briefing Domain Engine")
class BriefingRiskEvaluatorTest {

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
                new AirspacePathCheck(false, List.of(Map.of(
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
