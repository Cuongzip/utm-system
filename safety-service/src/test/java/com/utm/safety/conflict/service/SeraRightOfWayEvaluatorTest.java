package com.utm.safety.conflict.service;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.application.ConflictDomainAdapter;
import com.utm.safety.conflict.domain.model.EncounterGeometry;
import com.utm.safety.conflict.domain.model.TargetClass;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: SERA.3210 Right-of-Way Evaluator")
class SeraRightOfWayEvaluatorTest {

    private final SeraPriorityPolicy policy = new SeraPriorityPolicy();
    private final ConflictDomainAdapter adapter = new ConflictDomainAdapter();

    @Test
    @DisplayName("Manned aircraft always retains right of way over UAS")
    void evaluate_whenMannedMeetsUas_uasGivesWay() {
        var uas = new SeraPriorityPolicy.Participant(
                "flt-uas", TargetClass.SPECIAL_OPERATION_UAS, false, true, 100,
                10.7700, 106.7000, 90.0, 18.0);
        var manned = new SeraPriorityPolicy.Participant(
                "adsb-vn123", TargetClass.MANNED_AIRCRAFT, true, false, 0,
                10.7750, 106.7050, 180.0, 60.0);

        var decision = policy.evaluate(uas, manned);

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

        var decision = policy.evaluate(
                policy.participant(adapter.toFlightCandidate(emergencyFlight), adapter.toTelemetrySample(medTel), false),
                policy.participant(adapter.toFlightCandidate(deliveryFlight), adapter.toTelemetrySample(delTel), false));

        assertThat(decision.giveWayFlightId()).isEqualTo("flt-del");
        assertThat(decision.rightOfWayFlightId()).isEqualTo("flt-med");
        assertThat(decision.rightOfWayRule()).isEqualTo("SERA_3210_SPECIAL_OPS");
    }

    @Test
    @DisplayName("Converging aircraft that has the other on its right must give way (SERA.3210(c)(2))")
    void evaluate_whenConverging_aircraftWithTrafficOnRightGivesWay() {
        var northBound = new SeraPriorityPolicy.Participant(
                "flt-north", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7000, 0.0, 15.0);
        var westBoundFromEast = new SeraPriorityPolicy.Participant(
                "flt-west", TargetClass.STANDARD_UAS, false, false, 0,
                10.7720, 106.7020, 270.0, 15.0);

        var ab = policy.evaluate(northBound, westBoundFromEast);
        var ba = policy.evaluate(westBoundFromEast, northBound);

        assertThat(ab.encounterGeometry()).isEqualTo(EncounterGeometry.CONVERGING);
        assertThat(ab.giveWayFlightId()).isEqualTo("flt-north");
        assertThat(ab.rightOfWayRule()).isEqualTo("SERA_3210_CROSSING_RIGHT_YIELDS");
        assertThat(ba.giveWayFlightId()).isEqualTo("flt-north");
    }

    @Test
    @DisplayName("Overtaking aircraft approaching from abaft the beam gives way (SERA.3210(c)(3))")
    void evaluate_whenOvertakingFromAft_overtakerGivesWay() {
        var leadSlow = new SeraPriorityPolicy.Participant(
                "flt-lead", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7050, 90.0, 10.0);
        var trailingFast = new SeraPriorityPolicy.Participant(
                "flt-fast", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7020, 90.0, 20.0);

        var decision = policy.evaluate(leadSlow, trailingFast);

        assertThat(decision.encounterGeometry()).isEqualTo(EncounterGeometry.OVERTAKING);
        assertThat(decision.giveWayFlightId()).isEqualTo("flt-fast");
        assertThat(decision.rightOfWayFlightId()).isEqualTo("flt-lead");
        assertThat(decision.rightOfWayRule()).isEqualTo("SERA_3210_OVERTAKING_YIELDS");
    }

    @Test
    @DisplayName("Head-on encounter flags bilateral right-turn rule (SERA.3210(c)(1))")
    void evaluate_whenHeadOn_setsBothMustAlterRight() {
        var eastBound = new SeraPriorityPolicy.Participant(
                "flt-a", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7000, 90.0, 15.0);
        var westBound = new SeraPriorityPolicy.Participant(
                "flt-b", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7060, 270.0, 15.0);

        var decision = policy.evaluate(eastBound, westBound);

        assertThat(decision.encounterGeometry()).isEqualTo(EncounterGeometry.HEAD_ON);
        assertThat(decision.bothMustAlterRight()).isTrue();
        assertThat(decision.rightOfWayRule()).isEqualTo("SERA_3210_HEAD_ON_BOTH_RIGHT");
    }

    @Test
    @DisplayName("Converging forward-right traffic (30 deg) gives way over aft-right traffic (150 deg) regardless of ID order")
    void evaluate_whenForwardRightVsAftRight_aircraftWithForwardRightTrafficGivesWay() {
        var forwardRightSeer = new SeraPriorityPolicy.Participant(
                "flt-a", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7000, 0.0, 10.0);
        var aftRightSeer = new SeraPriorityPolicy.Participant(
                "flt-z", TargetClass.STANDARD_UAS, false, false, 0,
                10.77156, 106.70091, 60.0, 15.0);

        var ab = policy.evaluate(forwardRightSeer, aftRightSeer);
        var ba = policy.evaluate(aftRightSeer, forwardRightSeer);

        assertThat(ab.encounterGeometry()).isEqualTo(EncounterGeometry.CONVERGING);
        assertThat(ab.giveWayFlightId()).isEqualTo("flt-a");
        assertThat(ab.rightOfWayFlightId()).isEqualTo("flt-z");
        assertThat(ab.rightOfWayRule()).isEqualTo("SERA_3210_CROSSING_RIGHT_YIELDS");
        assertThat(ba.giveWayFlightId()).isEqualTo("flt-a");
        assertThat(ba.rightOfWayFlightId()).isEqualTo("flt-z");

        var equalSpeedForwardRight = new SeraPriorityPolicy.Participant(
                "flt-a", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7000, 0.0, 15.0);
        var equalSpeedAftRight = new SeraPriorityPolicy.Participant(
                "flt-z", TargetClass.STANDARD_UAS, false, false, 0,
                10.77138, 106.70118, 100.0, 15.0);

        var eqAb = policy.evaluate(equalSpeedForwardRight, equalSpeedAftRight);
        var eqBa = policy.evaluate(equalSpeedAftRight, equalSpeedForwardRight);

        assertThat(eqAb.encounterGeometry()).isEqualTo(EncounterGeometry.CONVERGING);
        assertThat(eqAb.giveWayFlightId()).isEqualTo("flt-a");
        assertThat(eqBa.giveWayFlightId()).isEqualTo("flt-a");
    }

    @Test
    @DisplayName("When both aircraft see each other in forward-right sector, closer alignment to 55 deg yields")
    void evaluate_whenBothInForwardRightSector_strongerForwardRightAlignmentYields() {
        var closerTo55Deg = new SeraPriorityPolicy.Participant(
                "flt-a", TargetClass.STANDARD_UAS, false, false, 0,
                10.7700, 106.7000, 0.0, 15.0);
        var widerRightAngle = new SeraPriorityPolicy.Participant(
                "flt-z", TargetClass.STANDARD_UAS, false, false, 0,
                10.7720, 106.7020, 125.0, 15.0);

        var ab = policy.evaluate(closerTo55Deg, widerRightAngle);
        var ba = policy.evaluate(widerRightAngle, closerTo55Deg);

        assertThat(ab.encounterGeometry()).isEqualTo(EncounterGeometry.CONVERGING);
        assertThat(ab.giveWayFlightId()).isEqualTo("flt-a");
        assertThat(ba.giveWayFlightId()).isEqualTo("flt-a");
    }
}
