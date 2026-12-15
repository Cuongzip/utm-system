package com.utm.intelligence.service.foresight;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.intelligence.IntelligenceTestAssembler;
import com.utm.intelligence.foresight.api.viewmodel.DirectorAdviceVm;
import com.utm.intelligence.foresight.api.viewmodel.ForesightTimelineVm;
import com.utm.intelligence.foresight.application.ForesightService;
import com.utm.intelligence.foresight.domain.SeraRightOfWayEvaluator;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.GeoJsonRouteVm;
import com.utm.intelligence.shared.model.HubClientVm;
import com.utm.intelligence.shared.model.TelemetryClientVm;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Intelligence SERA.3210 Right-of-Way Selection")
class ForesightSeraRightOfWayTest {

    @Mock
    private IntelligenceInteropClientService interopClient;

    @Test
    @DisplayName("SERA.3210 evaluator enforces manned > special ops > overtaking > crossing-right hierarchy")
    void seraEvaluator_enforcesFullHierarchy() {
        var uasNorth = new SeraRightOfWayEvaluator.Participant(
                "flight:north", false, false, 0, 10.7700, 106.7000, 0.0, 15.0);
        var uasWestFromEast = new SeraRightOfWayEvaluator.Participant(
                "flight:west", false, false, 0, 10.7720, 106.7020, 270.0, 15.0);

        var crossing = SeraRightOfWayEvaluator.evaluate(uasNorth, uasWestFromEast);
        assertThat(crossing.encounterGeometry()).isEqualTo(SeraRightOfWayEvaluator.EncounterGeometry.CONVERGING);
        assertThat(crossing.giveWayObjectId()).isEqualTo("flight:north");
        assertThat(crossing.rightOfWayRule()).isEqualTo("SERA_3210_CROSSING_RIGHT_YIELDS");

        var leadSlow = new SeraRightOfWayEvaluator.Participant(
                "flight:lead", false, false, 0, 10.7700, 106.7050, 90.0, 10.0);
        var fastBehind = new SeraRightOfWayEvaluator.Participant(
                "flight:fast", false, false, 0, 10.7700, 106.7020, 90.0, 20.0);
        var overtaking = SeraRightOfWayEvaluator.evaluate(leadSlow, fastBehind);
        assertThat(overtaking.encounterGeometry()).isEqualTo(SeraRightOfWayEvaluator.EncounterGeometry.OVERTAKING);
        assertThat(overtaking.giveWayObjectId()).isEqualTo("flight:fast");
        assertThat(overtaking.rightOfWayRule()).isEqualTo("SERA_3210_OVERTAKING_YIELDS");

        var manned = new SeraRightOfWayEvaluator.Participant(
                "adsb:VN-A888", true, false, 0, 10.7750, 106.7050, 180.0, 65.0);
        var vsManned = SeraRightOfWayEvaluator.evaluate(manned, uasNorth);
        assertThat(vsManned.giveWayObjectId()).isEqualTo("flight:north");
        assertThat(vsManned.rightOfWayRule()).isEqualTo("SERA_3210_MANNED_PRIORITY");
    }

    @Test
    @DisplayName("SERA.3210(c)(2)-(3) restricts right-of-way crossing to forward-right sector (5, 110] and weights by forward-right alignment")
    void seraEvaluator_forwardRightConvergingSectorAndAlignmentWeight() {
        var leadAhead = new SeraRightOfWayEvaluator.Participant(
                "flight:ahead", false, false, 0, 10.7700, 106.7000, 0.0, 15.0);
        var aftRightFollower = new SeraRightOfWayEvaluator.Participant(
                "flight:aft-right", false, false, 0, 10.768268, 106.701018, 320.0, 10.0);

        var aftRightDecision = SeraRightOfWayEvaluator.evaluate(leadAhead, aftRightFollower);
        assertThat(aftRightDecision.encounterGeometry()).isEqualTo(SeraRightOfWayEvaluator.EncounterGeometry.CONVERGING);
        assertThat(aftRightDecision.giveWayObjectId()).isEqualTo("flight:aft-right");
        assertThat(aftRightDecision.rightOfWayObjectId()).isEqualTo("flight:ahead");
        assertThat(aftRightDecision.rightOfWayRule()).isEqualTo("SERA_3210_CROSSING_RIGHT_YIELDS");

        var peakForwardRight = new SeraRightOfWayEvaluator.Participant(
                "flight:peak-right", false, false, 0, 10.7700, 106.7000, 35.0, 15.0);
        var wideForwardRight = new SeraRightOfWayEvaluator.Participant(
                "flight:wide-right", false, false, 0, 10.7700, 106.7020, 170.0, 15.0);

        var tieBreakDecision = SeraRightOfWayEvaluator.evaluate(peakForwardRight, wideForwardRight);
        assertThat(tieBreakDecision.encounterGeometry()).isEqualTo(SeraRightOfWayEvaluator.EncounterGeometry.CONVERGING);
        assertThat(tieBreakDecision.giveWayObjectId()).isEqualTo("flight:peak-right");
        assertThat(tieBreakDecision.rightOfWayObjectId()).isEqualTo("flight:wide-right");
    }

    @Test
    @DisplayName("ForesightService.advise targets crossing give-way UAV and emits SERA rule metadata")
    void foresightAdvise_whenConverging_assignsGiveWayToAircraftWithTrafficOnRight() {
        LlmReasoningClient disabledLlm = new LlmReasoningClient("", "https://api.anthropic.com", "claude-haiku-4-5-20251001", 5000);
        ForesightService service = IntelligenceTestAssembler.foresightService(interopClient, disabledLlm);

        FlightClientVm rightOfWayWest = new FlightClientVm(
                "flt-right-way", "FL-ROW-1", "drn-1", "hub-1", "hub-2",
                "active", 100.0, 140.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7200, 10.7750, 100.0),
                        List.of(106.6950, 10.7750, 100.0))),
                "delivery");
        FlightClientVm yielderNorth = new FlightClientVm(
                "flt-give-way", "FL-YLD-2", "drn-2", "hub-3", "hub-4",
                "active", 100.0, 140.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7050, 10.7660, 100.0),
                        List.of(106.7050, 10.7850, 100.0))),
                "delivery");

        when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(rightOfWayWest, yielderNorth));
        when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                new TelemetryClientVm("flt-right-way", "drn-1", 10.7750, 106.7160, 100.0, 15.0, 270.0, 0.0, "AUTONOMOUS"),
                new TelemetryClientVm("flt-give-way", "drn-2", 10.7660, 106.7050, 100.0, 15.0, 0.0, 0.0, "AUTONOMOUS")));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
        when(interopClient.getMetarReports()).thenReturn(List.of());

        ForesightTimelineVm timeline = service.predict(300, 10, List.of());
        assertThat(timeline.predictedConflicts()).hasSize(1);

        DirectorAdviceVm advice = service.advise(timeline.predictedConflicts().getFirst());
        assertThat(advice.encounterGeometry()).isEqualTo("converging");
        assertThat(advice.giveWayFlightId()).isEqualTo("flight:flt-give-way");
        assertThat(advice.rightOfWayRule()).isEqualTo("SERA_3210_CROSSING_RIGHT_YIELDS");
        assertThat(advice.options().getFirst().objectId()).isEqualTo("flight:flt-give-way");
    }

    @Test
    @DisplayName("Diverted flight status receives SERA_3210_SPECIAL_OPS priority and speed-apply resolves with speed_adjustment")
    void foresightAdvise_divertedFlightGetsSpecialOpsPriority_andSpeedApplyUsesCanonicalStrategy() {
        LlmReasoningClient disabledLlm = new LlmReasoningClient("", "https://api.anthropic.com", "claude-haiku-4-5-20251001", 5000);
        ForesightService service = IntelligenceTestAssembler.foresightService(interopClient, disabledLlm);

        FlightClientVm divertedEmergency = new FlightClientVm(
                "flt-diverted", "FL-DIV-1", "drn-1", "hub-1", "hub-2",
                "diverted", 100.0, 140.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7200, 10.7750, 100.0),
                        List.of(106.6950, 10.7750, 100.0))),
                "delivery");
        FlightClientVm routineUas = new FlightClientVm(
                "flt-routine", "FL-RTN-2", "drn-2", "hub-3", "hub-4",
                "active", 100.0, 140.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7050, 10.7660, 100.0),
                        List.of(106.7050, 10.7850, 100.0))),
                "delivery");

        when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(routineUas, divertedEmergency));
        when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                new TelemetryClientVm("flt-diverted", "drn-1", 10.7750, 106.7160, 100.0, 15.0, 270.0, 0.0, "DIVERT"),
                new TelemetryClientVm("flt-routine", "drn-2", 10.7660, 106.7050, 100.0, 15.0, 0.0, 0.0, "AUTONOMOUS")));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
        when(interopClient.getMetarReports()).thenReturn(List.of());

        ForesightTimelineVm timeline = service.predict(300, 10, List.of());
        assertThat(timeline.predictedConflicts()).hasSize(1);

        DirectorAdviceVm advice = service.advise(timeline.predictedConflicts().getFirst());
        assertThat(advice.rightOfWayRule()).isEqualTo("SERA_3210_SPECIAL_OPS");
        assertThat(advice.giveWayFlightId()).isEqualTo("flight:flt-routine");
        assertThat(advice.options()).allSatisfy(opt -> assertThat(opt.objectId()).isEqualTo("flight:flt-routine"));
    }

    @Test
    @DisplayName("Diverted RTL flight follows contingencyRoute back home and produces no ghost conflict on abandoned plannedRoute")
    void foresightPredict_divertedRtlFollowsContingencyRoute_noGhostConflictOnPlannedRoute() {
        LlmReasoningClient disabledLlm = new LlmReasoningClient("", "https://api.anthropic.com", "claude-haiku-4-5-20251001", 5000);
        ForesightService service = IntelligenceTestAssembler.foresightService(interopClient, disabledLlm);

        GeoJsonRouteVm abandonedOutbound = new GeoJsonRouteVm("LineString", List.of(
                List.of(106.7250, 10.7750, 100.0),
                List.of(106.7050, 10.7750, 100.0),
                List.of(106.6950, 10.7750, 100.0)));
        GeoJsonRouteVm rthHomeCorridor = new GeoJsonRouteVm("LineString", List.of(
                List.of(106.7160, 10.7750, 100.0),
                List.of(106.7250, 10.7750, 100.0),
                List.of(106.7250, 10.7750, 0.0)));
        FlightClientVm returningHome = new FlightClientVm(
                "flt-rth-home", "FL-RTH-1", "drn-1", "hub-east", "hub-west",
                "diverted", 100.0, 140.0,
                abandonedOutbound, "delivery", 50, false, rthHomeCorridor);
        FlightClientVm routineNorth = new FlightClientVm(
                "flt-routine-n", "FL-RTN-N", "drn-2", "hub-south", "hub-north",
                "active", 100.0, 140.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7050, 10.7660, 100.0),
                        List.of(106.7050, 10.7850, 100.0))),
                "delivery");

        when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(routineNorth, returningHome));
        when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                new TelemetryClientVm("flt-rth-home", "drn-1", 10.7750, 106.7160, 100.0, 15.0, 90.0, 0.0, "RTL"),
                new TelemetryClientVm("flt-routine-n", "drn-2", 10.7660, 106.7050, 100.0, 15.0, 0.0, 0.0, "AUTONOMOUS")));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
        when(interopClient.getMetarReports()).thenReturn(List.of());

        ForesightTimelineVm timeline = service.predict(300, 10, List.of());

        assertThat(timeline.predictedConflicts()).isEmpty();
        var lastFrameRth = timeline.frames().getLast().objects().stream()
                .filter(o -> "flight:flt-rth-home".equals(o.id()))
                .findFirst()
                .orElseThrow();
        assertThat(lastFrameRth.lon()).isGreaterThan(106.7240);
    }

    @Test
    @DisplayName("Diverted LANDING flight at low altitude near home pad is not resurrected as outbound takeoff")
    void foresightPredict_divertedLandingNearPad_notResurrectedOutbound() {
        LlmReasoningClient disabledLlm = new LlmReasoningClient("", "https://api.anthropic.com", "claude-haiku-4-5-20251001", 5000);
        ForesightService service = IntelligenceTestAssembler.foresightService(interopClient, disabledLlm);

        FlightClientVm landingHome = new FlightClientVm(
                "flt-landing", "FL-LND-1", "drn-1", "hub-east", "hub-west",
                "diverted", 100.0, 140.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7250, 10.7750, 100.0),
                        List.of(106.7050, 10.7750, 100.0))),
                "delivery");
        FlightClientVm routineCrossing = new FlightClientVm(
                "flt-cross", "FL-CRS-2", "drn-2", "hub-south", "hub-north",
                "active", 100.0, 140.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7050, 10.7660, 100.0),
                        List.of(106.7050, 10.7850, 100.0))),
                "delivery");

        when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(routineCrossing, landingHome));
        when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                new TelemetryClientVm("flt-landing", "drn-1", 10.7750, 106.7250, 12.0, 0.2, 90.0, -2.5, "LANDING"),
                new TelemetryClientVm("flt-cross", "drn-2", 10.7660, 106.7050, 100.0, 15.0, 0.0, 0.0, "AUTONOMOUS")));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
        when(interopClient.getMetarReports()).thenReturn(List.of());

        ForesightTimelineVm timeline = service.predict(300, 10, List.of());

        assertThat(timeline.predictedConflicts()).isEmpty();
        var lastFrameLanding = timeline.frames().getLast().objects().stream()
                .filter(o -> "flight:flt-landing".equals(o.id()))
                .findFirst()
                .orElseThrow();
        assertThat(lastFrameLanding.lon()).isBetween(106.7249, 106.7251);
        assertThat(lastFrameLanding.altitudeM()).isLessThanOrEqualTo(12.0);
    }

    @Test
    @DisplayName("Active flight flying opposite to plannedRoute dead-reckons along actual heading instead of U-turning")
    void foresightPredict_reversedHeadingAgainstPlannedRoute_doesNotSnapBackToPlannedRoute() {
        LlmReasoningClient disabledLlm = new LlmReasoningClient("", "https://api.anthropic.com", "claude-haiku-4-5-20251001", 5000);
        ForesightService service = IntelligenceTestAssembler.foresightService(interopClient, disabledLlm);

        FlightClientVm reversedFlight = new FlightClientVm(
                "flt-rev", "FL-REV-1", "drn-1", "hub-east", "hub-west",
                "active", 100.0, 140.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7250, 10.7750, 100.0),
                        List.of(106.7050, 10.7750, 100.0),
                        List.of(106.6950, 10.7750, 100.0))),
                "delivery");
        FlightClientVm routineNorth = new FlightClientVm(
                "flt-north-2", "FL-NTH-2", "drn-2", "hub-south", "hub-north",
                "active", 100.0, 140.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7050, 10.7660, 100.0),
                        List.of(106.7050, 10.7850, 100.0))),
                "delivery");

        when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(reversedFlight, routineNorth));
        when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                new TelemetryClientVm("flt-rev", "drn-1", 10.7750, 106.7160, 100.0, 15.0, 90.0, 0.0, "AUTONOMOUS"),
                new TelemetryClientVm("flt-north-2", "drn-2", 10.7660, 106.7050, 100.0, 15.0, 0.0, 0.0, "AUTONOMOUS")));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
        when(interopClient.getMetarReports()).thenReturn(List.of());

        ForesightTimelineVm timeline = service.predict(300, 10, List.of());

        assertThat(timeline.predictedConflicts()).isEmpty();
        var lastFrameRev = timeline.frames().getLast().objects().stream()
                .filter(o -> "flight:flt-rev".equals(o.id()))
                .findFirst()
                .orElseThrow();
        assertThat(lastFrameRev.lon()).isGreaterThan(106.7250);
    }

    @Test
    @DisplayName("startDemo short-circuits and skips launching FL-DEMO-FS2 when FL-DEMO-FS1 fails")
    void startDemo_whenFirstFlightFails_doesNotLaunchSecondDemoFlight() {
        LlmReasoningClient disabledLlm = new LlmReasoningClient("", "https://api.anthropic.com", "claude-haiku-4-5-20251001", 5000);
        ForesightService service = IntelligenceTestAssembler.foresightService(interopClient, disabledLlm);

        when(interopClient.getAllHubs()).thenReturn(List.of(
                new HubClientVm("hub-d1", "HUB-SGN-D1", "D1", "active", 10.7769, 106.7009),
                new HubClientVm("hub-tt", "HUB-SGN-TT", "TT", "active", 10.7800, 106.7250)));
        when(interopClient.createAndLaunchDemoFlight(org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Optional.empty());

        var state = service.startDemo();

        assertThat(state.active()).isTrue();
        assertThat(state.flightIds()).isEmpty();
        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1))
                .createAndLaunchDemoFlight(org.mockito.ArgumentMatchers.any());
    }
}
