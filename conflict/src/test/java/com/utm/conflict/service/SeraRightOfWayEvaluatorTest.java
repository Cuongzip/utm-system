package com.utm.conflict.service;

import com.utm.conflict.model.enumeration.EncounterGeometry;
import com.utm.conflict.model.enumeration.TargetClass;
import com.utm.conflict.viewmodel.client.FlightBriefVm;
import com.utm.conflict.viewmodel.client.TelemetryBriefVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: SERA.3210 Right-of-Way Evaluator")
class SeraRightOfWayEvaluatorTest {

    @Test
    @DisplayName("Manned aircraft always retains right of way over UAS")
    void evaluate_whenMannedMeetsUas_uasGivesWay() {
        var uas = new SeraRightOfWayEvaluator.Participant(
                "flt-uas", TargetClass.SPECIAL_OPERATION_UAS, false, true, 100,
                10.7700, 106.7000, 90.0, 18.0);
        var manned = new SeraRightOfWayEvaluator.Participant(
                "adsb-vn123", TargetClass.MANNED_AIRCRAFT, true, false, 0,
                10.7750, 106.7050, 180.0, 60.0);

        var decision = SeraRightOfWayEvaluator.evaluate(uas, manned);

        assertThat(decision.giveWayFlightId()).isEqualTo("flt-uas");
        assertThat(decision.rightOfWayFlightId()).isEqualTo("adsb-vn123");
        assertThat(decision.rightOfWayRule()).isEqualTo("SERA_3210_MANNED_PRIORITY");
    }

    @Test
    @DisplayName("Special or emergency UAS retains right of way over standard UAS")
    void evaluate_whenSpecialOpMeetsStandardUas_standardUasGivesWay() {
        FlightBriefVm emergencyFlight = new FlightBriefVm(
                "flt-med", "FL-MED", "drn-1", "hub-1", "hub-2", "active", 90.0,
                null, null, null, 20.0, 10.0, 10, false, null, "emergency");
        FlightBriefVm deliveryFlight = new FlightBriefVm(
                "flt-del", "FL-DEL", "drn-2", "hub-1", "hub-2", "active", 90.0,
                null, null, null, 20.0, 10.0, 10, false, null, "delivery");
        TelemetryBriefVm medTel = new TelemetryBriefVm("flt-med", "drn-1", 10.7700, 106.7000, 90.0, 15.0, 0.0);
        TelemetryBriefVm delTel = new TelemetryBriefVm("flt-del", "drn-2", 10.7720, 106.7020, 90.0, 15.0, 270.0);

        var decision = SeraRightOfWayEvaluator.evaluate(
                SeraRightOfWayEvaluator.participant(emergencyFlight, medTel, false),
                SeraRightOfWayEvaluator.participant(deliveryFlight, delTel, false));

        assertThat(decision.giveWayFlightId()).isEqualTo("flt-del");
        assertThat(decision.rightOfWayFlightId()).isEqualTo("flt-med");
        assertThat(decision.rightOfWayRule()).isEqualTo("SERA_3210_SPECIAL_OPS");
    }

    @Test
    @DisplayName("Converging aircraft that has the other on its right must give way (SERA.3210(c)(2))")
    void evaluate_whenConverging_aircraftWithTrafficOnRightGivesWay() {
        var northBound = new SeraRightOfWayEvaluator.Participant(
                "flt-north", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7000, 0.0, 15.0);
        var westBoundFromEast = new SeraRightOfWayEvaluator.Participant(
                "flt-west", TargetClass.STANDARD_UAS, false, false, 0,
                10.7720, 106.7020, 270.0, 15.0);

        var ab = SeraRightOfWayEvaluator.evaluate(northBound, westBoundFromEast);
        var ba = SeraRightOfWayEvaluator.evaluate(westBoundFromEast, northBound);

        assertThat(ab.encounterGeometry()).isEqualTo(EncounterGeometry.CONVERGING);
        assertThat(ab.giveWayFlightId()).isEqualTo("flt-north");
        assertThat(ab.rightOfWayRule()).isEqualTo("SERA_3210_CROSSING_RIGHT_YIELDS");
        assertThat(ba.giveWayFlightId()).isEqualTo("flt-north");
    }

    @Test
    @DisplayName("Overtaking aircraft approaching from abaft the beam gives way (SERA.3210(c)(3))")
    void evaluate_whenOvertakingFromAft_overtakerGivesWay() {
        var leadSlow = new SeraRightOfWayEvaluator.Participant(
                "flt-lead", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7050, 90.0, 10.0);
        var trailingFast = new SeraRightOfWayEvaluator.Participant(
                "flt-fast", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7020, 90.0, 20.0);

        var decision = SeraRightOfWayEvaluator.evaluate(leadSlow, trailingFast);

        assertThat(decision.encounterGeometry()).isEqualTo(EncounterGeometry.OVERTAKING);
        assertThat(decision.giveWayFlightId()).isEqualTo("flt-fast");
        assertThat(decision.rightOfWayFlightId()).isEqualTo("flt-lead");
        assertThat(decision.rightOfWayRule()).isEqualTo("SERA_3210_OVERTAKING_YIELDS");
    }

    @Test
    @DisplayName("Head-on encounter flags bilateral right-turn rule (SERA.3210(c)(1))")
    void evaluate_whenHeadOn_setsBothMustAlterRight() {
        var eastBound = new SeraRightOfWayEvaluator.Participant(
                "flt-a", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7000, 90.0, 15.0);
        var westBound = new SeraRightOfWayEvaluator.Participant(
                "flt-b", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7060, 270.0, 15.0);

        var decision = SeraRightOfWayEvaluator.evaluate(eastBound, westBound);

        assertThat(decision.encounterGeometry()).isEqualTo(EncounterGeometry.HEAD_ON);
        assertThat(decision.bothMustAlterRight()).isTrue();
        assertThat(decision.rightOfWayRule()).isEqualTo("SERA_3210_HEAD_ON_BOTH_RIGHT");
    }
}
