package com.utm.intelligence.service;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.intelligence.service.client.IntelligenceInteropClientService;
import com.utm.intelligence.viewmodel.IntelligenceDtos.AirspaceCheckPathClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ChatMessageVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.CopilotChatPostVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.CopilotChatResponseVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DirectorAdviceVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DemoFlightLaunchSpec;
import com.utm.intelligence.viewmodel.IntelligenceDtos.DemoStateVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.FlightAssessmentVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.FlightBriefingVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.FlightClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ForesightApplyPostVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ForesightTimelineVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.GeoJsonRouteVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.HubClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.LaunchedDemoFlightVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.PredictedConflictVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.ResolutionManeuverVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.TelemetryClientVm;
import com.utm.intelligence.viewmodel.IntelligenceDtos.WeatherGoNoGoClientVm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Intelligence Microservice (Briefing, Foresight & Copilot)")
class IntelligenceServicesTest {

    @Mock
    private IntelligenceInteropClientService interopClient;

    private LlmReasoningClient disabledLlmClient;
    private BriefingService briefingService;
    private ForesightService foresightService;
    private CopilotService copilotService;

    @BeforeEach
    void setUp() {
        disabledLlmClient = new LlmReasoningClient("", "https://api.anthropic.com", "claude-haiku-4-5-20251001", 5000);
        briefingService = new BriefingService(interopClient, disabledLlmClient);
        foresightService = new ForesightService(interopClient, disabledLlmClient);
        copilotService = new CopilotService(interopClient, briefingService, disabledLlmClient);
    }

    @Test
    @DisplayName("BriefingService - aggregates GREEN verdict and deterministic GO assessment when all sections clear")
    void briefingService_whenAllClear_returnsGreenAndGo() {
        FlightClientVm flight = new FlightClientVm(
                "flt-1", "FLT-VN-001", "drn-1", "hub-sgn", "hub-tdc",
                "scheduled", 80.0, 100.0, null);
        HubClientVm depHub = new HubClientVm("hub-sgn", "HUB-SGN", "Saigon Central Hub", "ACTIVE", 10.7769, 106.7009);
        HubClientVm arrHub = new HubClientVm("hub-tdc", "HUB-TDC", "Thu Duc Hub", "ACTIVE", 10.8500, 106.7700);
        WeatherGoNoGoClientVm wx = new WeatherGoNoGoClientVm(
                "hub-sgn", "Saigon Central Hub", "GO", 4.2, 6.0, 120, 9999.0, "VFR", "VVTS", List.of());

        when(interopClient.getFlightById("flt-1")).thenReturn(Optional.of(flight));
        when(interopClient.getHubById("hub-sgn")).thenReturn(Optional.of(depHub));
        when(interopClient.getHubById("hub-tdc")).thenReturn(Optional.of(arrHub));
        when(interopClient.getWeatherGoNoGo("hub-sgn")).thenReturn(Optional.of(wx));
        when(interopClient.checkAirspacePath(anyList())).thenReturn(Optional.of(new AirspaceCheckPathClientVm(true, List.of())));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
        when(interopClient.getNotams()).thenReturn(List.of());

        FlightBriefingVm briefing = briefingService.getFlightBriefing("flt-1");
        assertThat(briefing.verdict()).isEqualTo("GREEN");

        FlightAssessmentVm assessment = briefingService.assessFlight("flt-1");
        assertThat(assessment.ai().decision()).isEqualTo("GO");
        assertThat(assessment.ai().blockingReasons()).isEmpty();
    }

    @Test
    @DisplayName("ForesightService - demo scenario predicts 4D CPA conflict and altitude maneuver resolves it")
    void foresightService_demoPredictAdviseAndSimulateResolution() {
        when(interopClient.getFlights("active", null)).thenReturn(List.of());
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());

        foresightService.startDemo();
        ForesightTimelineVm timeline = foresightService.predict(600, 5, List.of());

        assertThat(timeline.objects()).hasSize(2);
        assertThat(timeline.predictedConflicts()).hasSize(1);

        PredictedConflictVm conflict = timeline.predictedConflicts().get(0);
        assertThat(conflict.minSeparationM()).isLessThan(150);

        DirectorAdviceVm advice = foresightService.advise(conflict);
        assertThat(advice.source()).isEqualTo("deterministic");
        assertThat(advice.options()).hasSize(3);

        var recommended = advice.options().get(advice.recommendedIndex());
        ResolutionManeuverVm maneuver = new ResolutionManeuverVm(
                recommended.objectId(),
                recommended.kind(),
                recommended.delaySec(),
                recommended.altitudeDeltaM(),
                recommended.lateralOffsetM());

        ForesightTimelineVm resolvedTimeline = foresightService.predict(600, 5, List.of(maneuver));
        assertThat(resolvedTimeline.predictedConflicts()).isEmpty();
        foresightService.resetDemo();
    }

    @Test
    @DisplayName("ForesightService - real-flight demo launches X-crossing flights, follows route waypoints, previews all 3 options, and cleans up on reset")
    void foresightService_realFlightDemoStartApplyAndReset() {
        HubClientVm d1 = new HubClientVm("hub-d1", "HUB-SGN-D1", "Saigon Central", "ACTIVE", 10.7769, 106.7009);
        HubClientVm tt = new HubClientVm("hub-tt", "HUB-SGN-TT", "Thu Thiem", "ACTIVE", 10.7850, 106.7350);
        HubClientVm td = new HubClientVm("hub-td", "HUB-SGN-TD", "Thu Duc Hub", "ACTIVE", 10.8490, 106.7710);
        HubClientVm d7 = new HubClientVm("hub-d7", "HUB-SGN-D7", "Phu My Hung", "ACTIVE", 10.7290, 106.7210);
        when(interopClient.getAllHubs()).thenReturn(List.of(d1, tt, td, d7));

        java.util.List<DemoFlightLaunchSpec> capturedSpecs = new java.util.ArrayList<>();
        org.mockito.Mockito.doAnswer(inv -> {
            DemoFlightLaunchSpec spec = inv.getArgument(0);
            capturedSpecs.add(spec);
            String fid = spec.flightNumberPrefix().endsWith("1") ? "flt-demo-1" : "flt-demo-2";
            String did = spec.flightNumberPrefix().endsWith("1") ? "drn-demo-1" : "drn-demo-2";
            return Optional.of(new LaunchedDemoFlightVm(
                    fid, spec.flightNumberPrefix() + "-1001", did, spec.departureHubId(), "sim-" + fid));
        }).when(interopClient).createAndLaunchDemoFlight(org.mockito.ArgumentMatchers.any(DemoFlightLaunchSpec.class));

        DemoStateVm started = foresightService.startDemo();
        assertThat(started.active()).isTrue();
        assertThat(started.flightIds()).containsExactly("flt-demo-1", "flt-demo-2");
        assertThat(capturedSpecs).hasSize(2);
        assertThat(capturedSpecs.get(0).arrivalHubId()).isEqualTo("hub-td");
        assertThat(capturedSpecs.get(1).arrivalHubId()).isEqualTo("hub-d7");

        FlightClientVm f1 = new FlightClientVm(
                "flt-demo-1", "FL-DEMO-FS1-1001", "drn-demo-1", "hub-d1", "hub-td",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7009, 10.7769, 0.0),
                        List.of(106.7009, 10.7769, 20.0),
                        List.of(106.72053, 10.77047, 100.0),
                        List.of(106.7710, 10.8490, 0.0))));
        FlightClientVm f2 = new FlightClientVm(
                "flt-demo-2", "FL-DEMO-FS2-1001", "drn-demo-2", "hub-tt", "hub-d7",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7350, 10.7850, 0.0),
                        List.of(106.7350, 10.7850, 20.0),
                        List.of(106.72053, 10.77047, 100.0),
                        List.of(106.7210, 10.7290, 0.0))));

        when(interopClient.getFlights("active", null)).thenReturn(List.of(f1, f2));
        when(interopClient.getFlights("diverted", null)).thenReturn(List.of());
        when(interopClient.getLatestTelemetryByFlight("flt-demo-1")).thenReturn(Optional.empty());
        when(interopClient.getLatestTelemetryByFlight("flt-demo-2")).thenReturn(Optional.empty());
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
        when(interopClient.getFlightById("flt-demo-1")).thenReturn(Optional.of(f1));
        when(interopClient.sendDroneCommand(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

        ForesightTimelineVm timeline = foresightService.predict(600, 10, List.of());
        assertThat(timeline.objects()).hasSize(2);
        assertThat(timeline.predictedConflicts()).hasSize(1);

        var lastFrameObjs = timeline.frames().getLast().objects();
        var f2Final = lastFrameObjs.stream()
                .filter(o -> "flight:flt-demo-2".equals(o.id()))
                .findFirst()
                .orElseThrow();
        assertThat(ForesightService.haversineMeters(f2Final.lat(), f2Final.lon(), 10.7290, 106.7210))
                .isLessThan(20.0);

        PredictedConflictVm cpa = timeline.predictedConflicts().getFirst();
        DirectorAdviceVm advice = foresightService.advise(cpa);
        assertThat(advice.options()).hasSize(3);

        for (var opt : advice.options()) {
            ForesightTimelineVm simulated = foresightService.predict(600, 10, List.of(
                    new ResolutionManeuverVm(opt.objectId(), opt.kind(), opt.delaySec(),
                            opt.altitudeDeltaM(), opt.lateralOffsetM())));
            assertThat(simulated.predictedConflicts())
                    .as("Simulated option %s should clear all predicted conflicts", opt.kind())
                    .isEmpty();
        }

        var altOpt = advice.options().get(advice.recommendedIndex());
        ForesightTimelineVm afterApply = foresightService.applyResolution(new ForesightApplyPostVm(
                new ResolutionManeuverVm(altOpt.objectId(), altOpt.kind(), altOpt.delaySec(),
                        altOpt.altitudeDeltaM(), altOpt.lateralOffsetM()),
                cpa.id(), 300, 5));
        assertThat(afterApply.predictedConflicts()).isEmpty();
        org.mockito.Mockito.verify(interopClient).sendDroneCommand(
                org.mockito.ArgumentMatchers.eq("drn-demo-1"),
                org.mockito.ArgumentMatchers.eq("flt-demo-1"),
                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                org.mockito.ArgumentMatchers.eq(1),
                org.mockito.ArgumentMatchers.anyMap());

        var afterReset = foresightService.resetDemo();
        assertThat(afterReset.active()).isFalse();
        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.atLeastOnce())
                .cleanupDemoScenario(org.mockito.ArgumentMatchers.anyCollection(), org.mockito.ArgumentMatchers.anyMap());
    }

    @Test
    @DisplayName("ForesightService - Auto-ATC computes dual countdown, fires at hard TCPA <=50s floor, and avoids duplicate firing")
    void foresightService_autoResolveCountdownAndWatchdog_executesRecommendedManeuverOnTimeout() {
        // Distant pair -> countdown starts at 40s and watchdog does NOT fire early
        FlightClientVm far1 = new FlightClientVm(
                "flt-far-1", "FL-FAR-1", "drn-far-1", "hub-1", "hub-2",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7000, 10.7700, 100.0),
                        List.of(106.7600, 10.7700, 100.0))));
        FlightClientVm far2 = new FlightClientVm(
                "flt-far-2", "FL-FAR-2", "drn-far-2", "hub-3", "hub-4",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7300, 10.7400, 100.0),
                        List.of(106.7300, 10.8000, 100.0))));
        when(interopClient.getFlights("active", null)).thenReturn(List.of(far1, far2));
        when(interopClient.getFlights("diverted", null)).thenReturn(List.of());
        when(interopClient.getLatestTelemetryByFlight("flt-far-1")).thenReturn(Optional.of(
                new TelemetryClientVm("flt-far-1", "drn-far-1", 10.7700, 106.7000, 100.0, 15.0, 90.0, 0.0)));
        when(interopClient.getLatestTelemetryByFlight("flt-far-2")).thenReturn(Optional.of(
                new TelemetryClientVm("flt-far-2", "drn-far-2", 10.7400, 106.7300, 100.0, 15.0, 0.0, 0.0)));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());

        ForesightTimelineVm farTimeline = foresightService.predict(600, 10, List.of());
        assertThat(farTimeline.autoResolveEnabled()).isTrue();
        assertThat(farTimeline.predictedConflicts()).hasSize(1);
        assertThat(farTimeline.predictedConflicts().getFirst().autoResolveInSec()).isEqualTo(40);

        foresightService.evaluateAutoDeconflictionTick();
        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never())
                .sendDroneCommand(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyInt(),
                        org.mockito.ArgumentMatchers.anyMap());

        // Converging pair with CPA at T=30s (<= 50s hard floor) -> autoResolveInSec == 0 & watchdog fires
        FlightClientVm near1 = new FlightClientVm(
                "flt-near-1", "FL-NEAR-1", "drn-near-1", "hub-1", "hub-2",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7000, 10.7700, 100.0),
                        List.of(106.7200, 10.7700, 100.0))));
        FlightClientVm near2 = new FlightClientVm(
                "flt-near-2", "FL-NEAR-2", "drn-near-2", "hub-3", "hub-4",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7040, 10.7660, 100.0),
                        List.of(106.7040, 10.7860, 100.0))));
        when(interopClient.getFlights("active", null)).thenReturn(List.of(near1, near2));
        when(interopClient.getFlightById("flt-near-1")).thenReturn(Optional.of(near1));
        when(interopClient.getLatestTelemetryByFlight("flt-near-1")).thenReturn(Optional.of(
                new TelemetryClientVm("flt-near-1", "drn-near-1", 10.7700, 106.7000, 100.0, 15.0, 90.0, 0.0)));
        when(interopClient.getLatestTelemetryByFlight("flt-near-2")).thenReturn(Optional.of(
                new TelemetryClientVm("flt-near-2", "drn-near-2", 10.7660, 106.7040, 100.0, 15.0, 0.0, 0.0)));
        when(interopClient.sendDroneCommand(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

        ForesightTimelineVm nearTimeline = foresightService.predict(300, 10, List.of());
        assertThat(nearTimeline.predictedConflicts()).hasSize(1);
        assertThat(nearTimeline.predictedConflicts().getFirst().timeToConflictSec()).isLessThanOrEqualTo(50);
        assertThat(nearTimeline.predictedConflicts().getFirst().autoResolveInSec()).isZero();

        // Short horizon poll must NOT reset/prune countdown or break watchdog detection
        ForesightTimelineVm shortHorizonTimeline = foresightService.predict(180, 10, List.of());
        assertThat(shortHorizonTimeline.predictedConflicts()).hasSize(1);

        foresightService.evaluateAutoDeconflictionTick();
        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                org.mockito.ArgumentMatchers.eq("drn-near-1"),
                org.mockito.ArgumentMatchers.eq("flt-near-1"),
                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                org.mockito.ArgumentMatchers.eq(1),
                org.mockito.ArgumentMatchers.anyMap());

        ForesightTimelineVm afterAuto = foresightService.predict(300, 10, List.of());
        assertThat(afterAuto.predictedConflicts()).isEmpty();
        assertThat(afterAuto.lastAutoResolution()).isNotNull();
        assertThat(afterAuto.lastAutoResolution().kind()).isEqualTo("altitude");
        assertThat(afterAuto.lastAutoResolution().reason()).isEqualTo("hard_tcpa_floor");

        // Second immediate tick does not re-dispatch duplicate commands
        foresightService.evaluateAutoDeconflictionTick();
        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyMap());
        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).resolveConflictsForFlight(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyMap());
    }

    @Test
    @DisplayName("ForesightService - failed C2 dispatch prevents phantom override, retry skip, and fake lastAutoResolution")
    void foresightService_whenC2DispatchFails_doesNotMaskConflictOrRecordAutoResolution() {
        FlightClientVm near1 = new FlightClientVm(
                "flt-fail-1", "FL-FAIL-1", "drn-fail-1", "hub-1", "hub-2",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7000, 10.7700, 100.0),
                        List.of(106.7200, 10.7700, 100.0))));
        FlightClientVm near2 = new FlightClientVm(
                "flt-fail-2", "FL-FAIL-2", "drn-fail-2", "hub-3", "hub-4",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7040, 10.7660, 100.0),
                        List.of(106.7040, 10.7860, 100.0))));
        when(interopClient.getFlights("active", null)).thenReturn(List.of(near1, near2));
        when(interopClient.getFlights("diverted", null)).thenReturn(List.of());
        when(interopClient.getFlightById("flt-fail-1")).thenReturn(Optional.of(near1));
        when(interopClient.getLatestTelemetryByFlight("flt-fail-1")).thenReturn(Optional.of(
                new TelemetryClientVm("flt-fail-1", "drn-fail-1", 10.7700, 106.7000, 100.0, 15.0, 90.0, 0.0)));
        when(interopClient.getLatestTelemetryByFlight("flt-fail-2")).thenReturn(Optional.of(
                new TelemetryClientVm("flt-fail-2", "drn-fail-2", 10.7660, 106.7040, 100.0, 15.0, 0.0, 0.0)));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
        when(interopClient.sendDroneCommand(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyMap())).thenReturn(false);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> foresightService.applyResolution(
                new ForesightApplyPostVm(
                        new ResolutionManeuverVm("flight:flt-fail-1", "altitude", null, -50.0, null),
                        "pc-flight:flt-fail-1::flight:flt-fail-2", 300, 10)))
                .isInstanceOf(IllegalStateException.class);

        foresightService.evaluateAutoDeconflictionTick();
        ForesightTimelineVm afterFailedTick = foresightService.predict(300, 10, List.of());
        assertThat(afterFailedTick.predictedConflicts()).hasSize(1);
        assertThat(afterFailedTick.lastAutoResolution()).isNull();
        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).resolveConflictsForFlight(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyMap());
    }

    @Test
    @DisplayName("ForesightService - disabling Auto-ATC clears countdown and prevents watchdog C2 dispatch")
    void foresightService_whenAutoResolveDisabled_watchdogDoesNotDispatchCommand() {
        FlightClientVm near1 = new FlightClientVm(
                "flt-dis-1", "FL-DIS-1", "drn-dis-1", "hub-1", "hub-2",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7000, 10.7700, 100.0),
                        List.of(106.7200, 10.7700, 100.0))));
        FlightClientVm near2 = new FlightClientVm(
                "flt-dis-2", "FL-DIS-2", "drn-dis-2", "hub-3", "hub-4",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7040, 10.7660, 100.0),
                        List.of(106.7040, 10.7860, 100.0))));
        when(interopClient.getFlights("active", null)).thenReturn(List.of(near1, near2));
        when(interopClient.getFlights("diverted", null)).thenReturn(List.of());
        when(interopClient.getLatestTelemetryByFlight("flt-dis-1")).thenReturn(Optional.of(
                new TelemetryClientVm("flt-dis-1", "drn-dis-1", 10.7700, 106.7000, 100.0, 15.0, 90.0, 0.0)));
        when(interopClient.getLatestTelemetryByFlight("flt-dis-2")).thenReturn(Optional.of(
                new TelemetryClientVm("flt-dis-2", "drn-dis-2", 10.7660, 106.7040, 100.0, 15.0, 0.0, 0.0)));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());

        var cfg = foresightService.setAutoResolveEnabled(false);
        assertThat(cfg.enabled()).isFalse();

        ForesightTimelineVm timeline = foresightService.predict(300, 10, List.of());
        assertThat(timeline.autoResolveEnabled()).isFalse();
        assertThat(timeline.predictedConflicts()).hasSize(1);
        assertThat(timeline.predictedConflicts().getFirst().autoResolveInSec()).isNull();

        foresightService.evaluateAutoDeconflictionTick();
        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never())
                .sendDroneCommand(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyInt(),
                        org.mockito.ArgumentMatchers.anyMap());
    }

    @Test
    @DisplayName("ForesightService - LLM advisor refines wording/ranking without overriding physics-verified parameters")
    void foresightService_adviseWithMockedLlm_preservesPhysicsVerifiedParameters() throws Exception {
        LlmReasoningClient mockLlm = org.mockito.Mockito.mock(LlmReasoningClient.class);
        when(mockLlm.isEnabled()).thenReturn(true);
        ForesightService aiForesight = new ForesightService(interopClient, mockLlm);

        when(interopClient.getFlights("active", null)).thenReturn(List.of());
        when(interopClient.getFlights("diverted", null)).thenReturn(List.of());
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());

        aiForesight.startDemo();
        ForesightTimelineVm demoTimeline = aiForesight.predict(600, 5, List.of());
        PredictedConflictVm cpa = demoTimeline.predictedConflicts().getFirst();

        String fakeJson = """
                {
                  "summary": "AI verified crossing alert.",
                  "cause": "Converging trajectories at equal cruise flight level.",
                  "recommendedIndex": 1,
                  "options": [
                    {"index": 0, "label": "AI Hold Clearance", "rationale": "Hold allows clear crossing.", "sideEffects": "Schedule impact"},
                    {"index": 1, "label": "AI Step Climb", "rationale": "Zero-delay vertical split.", "sideEffects": "Safe AGL"}
                  ]
                }
                """;
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        org.mockito.Mockito.doAnswer(inv -> {
            Class<?> targetClass = inv.getArgument(2);
            return Optional.of(mapper.readValue(fakeJson, targetClass));
        }).when(mockLlm).generateStructuredJson(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyInt());

        DirectorAdviceVm advice = aiForesight.advise(cpa);
        assertThat(advice.source()).isEqualTo("ai");
        assertThat(advice.summary()).isEqualTo("AI verified crossing alert.");
        assertThat(advice.options()).hasSize(3);
        assertThat(advice.options().get(0).label()).isEqualTo("AI Hold Clearance");
        assertThat(advice.options().get(0).kind()).isEqualTo("hold");
        assertThat(advice.options().get(0).delaySec()).isNotNull();
        assertThat(advice.options().get(1).kind()).isEqualTo("altitude");
        assertThat(advice.options().get(1).altitudeDeltaM()).isNotNull();
        aiForesight.resetDemo();
    }

    @Test
    @DisplayName("CopilotService - dispatches read tools and returns confirm-gated propose_authorize_flight without executing")
    void copilotService_proposesAuthorizationWithoutExecuting() {
        FlightClientVm scheduledFlight = new FlightClientVm(
                "flt-auth-1", "FLT-VN-888", "drn-1", "hub-sgn", "hub-tdc",
                "scheduled", 60.0, 90.0, null);
        when(interopClient.getFlights("scheduled", null)).thenReturn(List.of(scheduledFlight));
        when(interopClient.getFlightById("flt-auth-1")).thenReturn(Optional.of(scheduledFlight));
        when(interopClient.getFleetOverview()).thenReturn(Map.of("totalDrones", 6, "availableDrones", 4));

        CopilotChatPostVm req = new CopilotChatPostVm(List.of(
                new ChatMessageVm("user", "Check fleet status and authorize flight FLT-VN-888")));

        CopilotChatResponseVm res = copilotService.chat(req);

        assertThat(res.toolTrace()).hasSize(2);
        assertThat(res.proposedActions()).hasSize(1);
        assertThat(res.proposedActions().get(0).kind()).isEqualTo("authorize_flight");
        assertThat(res.proposedActions().get(0).path()).isEqualTo("/api/v1/flights/flt-auth-1/authorize");
    }

    @Test
    @DisplayName("CopilotService - propose_resolve_conflict emits valid strategy & actions contract")
    void copilotService_proposeResolveConflict_matchesConflictResolvePostVmContract() {
        var outcome = copilotService.dispatchTool("propose_resolve_conflict", Map.of(
                "conflictId", "cnf-42",
                "rationale", "Hold secondary drone to clear CPA"));

        assertThat(outcome.proposal()).isNotNull();
        assertThat(outcome.proposal().path()).isEqualTo("/api/v1/conflicts/cnf-42/resolve");
        assertThat(outcome.proposal().body()).containsEntry("strategy", "hold");
        assertThat(outcome.proposal().body()).containsKey("actions");
    }

    @Test
    @DisplayName("IntelligenceDtos - deserializes weather-ais ADS-B, NOTAM, and emergency page aliases cleanly")
    void intelligenceDtos_deserializesUpstreamAliasesCorrectly() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var adsb = mapper.readValue("""
                {"count":1,"aircraft":[{"hex":"888123","callsign":"HVN214","latitude":10.82,"longitude":106.66,
                  "altitudeFt":3000.0,"groundSpeedKt":180.0,"headingDeg":250.0,"verticalRateFpm":-500.0,"onGround":false}]}
                """, com.utm.intelligence.viewmodel.IntelligenceDtos.AdsbResponseClientVm.class);
        assertThat(adsb.total()).isEqualTo(1);
        assertThat(adsb.aircraft().get(0).lat()).isEqualTo(10.82);
        assertThat(adsb.aircraft().get(0).lon()).isEqualTo(106.66);
        assertThat(adsb.aircraft().get(0).trackDeg()).isEqualTo(250.0);

        var notams = mapper.readValue("""
                {"count":1,"notams":[{"id":"N1","icao":"VVTS","subject":"Prohibited area","severity":"critical",
                  "latitude":10.82,"longitude":106.65,"radiusNm":2.0,"lowerLimitM":0.0,"upperLimitM":1200.0,
                  "validFrom":"2026-11-24T00:00:00Z","text":"VIP TFR"}]}
                """, com.utm.intelligence.viewmodel.IntelligenceDtos.NotamResponseClientVm.class);
        assertThat(notams.total()).isEqualTo(1);
        assertThat(notams.items()).hasSize(1);
        assertThat(notams.items().get(0).significance()).isEqualTo("critical");
        assertThat(notams.items().get(0).effectiveLowerFt()).isEqualTo(0);

        var emPage = mapper.readValue("""
                {"data":[{"id":"inc-1","incidentNumber":"EMG-001","emergencyType":"battery_critical",
                  "severity":"critical","status":"active","message":"Low battery","droneId":"drn-1"}],"total":1}
                """, com.utm.intelligence.viewmodel.IntelligenceDtos.EmergencyPageClientVm.class);
        assertThat(emPage.total()).isEqualTo(1);
        assertThat(emPage.items()).hasSize(1);
        assertThat(emPage.items().get(0).incidentNumber()).isEqualTo("EMG-001");
    }

    @Test
    @DisplayName("ForesightService - heading-aware waypoint extraction advances past corner without predicting backward")
    void foresightService_afterPassingCornerWaypoint_projectsForwardWithoutReversing() {
        double crossLat = 10.7705;
        double crossLon = 106.7205;
        double destLat = 10.8490;
        double destLon = 106.7710;

        FlightClientVm cornerFlight = new FlightClientVm(
                "flt-corner-1", "FL-DEMO-FS1-CORNER", "drn-corner-1", "hub-d1", "hub-td",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7009, 10.7769, 100.0),
                        List.of(crossLon, crossLat, 100.0),
                        List.of(destLon, destLat, 100.0))));

        // Drone just turned northeast ~50m past crossing, positioned slightly inside corner
        double curLat = 10.77092;
        double curLon = 106.72045;
        when(interopClient.getFlights("active", null)).thenReturn(List.of(cornerFlight));
        when(interopClient.getFlights("diverted", null)).thenReturn(List.of());
        when(interopClient.getLatestTelemetryByFlight("flt-corner-1")).thenReturn(Optional.of(
                new TelemetryClientVm("flt-corner-1", "drn-corner-1", curLat, curLon, 100.0, 16.0, 32.0, 0.0)));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());

        ForesightTimelineVm timeline = foresightService.predict(120, 10, List.of());
        assertThat(timeline.frames()).hasSizeGreaterThanOrEqualTo(3);

        var t0 = timeline.frames().get(0).objects().get(0);
        var t10 = timeline.frames().get(1).objects().get(0);
        var t20 = timeline.frames().get(2).objects().get(0);

        double distCrossT0 = ForesightService.haversineMeters(t0.lat(), t0.lon(), crossLat, crossLon);
        double distCrossT10 = ForesightService.haversineMeters(t10.lat(), t10.lon(), crossLat, crossLon);
        double distCrossT20 = ForesightService.haversineMeters(t20.lat(), t20.lon(), crossLat, crossLon);

        assertThat(distCrossT10).isGreaterThan(distCrossT0);
        assertThat(distCrossT20).isGreaterThan(distCrossT10);

        double distDestT0 = ForesightService.haversineMeters(t0.lat(), t0.lon(), destLat, destLon);
        double distDestT20 = ForesightService.haversineMeters(t20.lat(), t20.lon(), destLat, destLon);
        assertThat(distDestT20).isLessThan(distDestT0);
    }

    @Test
    @DisplayName("ForesightService - uses batch getActiveTelemetry snapshot and skips per-flight latest HTTP calls")
    void foresightService_whenBatchActiveTelemetryPresent_skipsPerFlightLatestCalls() {
        FlightClientVm f1 = new FlightClientVm(
                "flt-batch-1", "FL-BATCH-1", "drn-batch-1", "hub-1", "hub-2",
                "active", 100.0, 120.0,
                new GeoJsonRouteVm("LineString", List.of(
                        List.of(106.7000, 10.7700, 100.0),
                        List.of(106.7200, 10.7700, 100.0))));
        when(interopClient.getFlights("active", null)).thenReturn(List.of(f1));
        when(interopClient.getFlights("diverted", null)).thenReturn(List.of());
        when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                new TelemetryClientVm("flt-batch-1", "drn-batch-1", 10.7700, 106.7000, 100.0, 15.0, 90.0, 0.0)));
        when(interopClient.getAdsbAircraft()).thenReturn(List.of());

        ForesightTimelineVm timeline = foresightService.predict(120, 10, List.of());

        assertThat(timeline.objects()).hasSize(1);
        org.mockito.Mockito.verify(interopClient).getActiveTelemetry();
        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never())
                .getLatestTelemetryByFlight("flt-batch-1");
    }
}
