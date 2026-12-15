package com.utm.intelligence.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.intelligence.IntelligenceTestAssembler;
import com.utm.intelligence.ai.api.viewmodel.briefing.AiAssessmentDecisionVm;
import com.utm.intelligence.ai.api.viewmodel.briefing.FlightAssessmentVm;
import com.utm.intelligence.ai.api.viewmodel.briefing.FlightBriefingVm;
import com.utm.intelligence.ai.api.viewmodel.copilot.ChatMessageVm;
import com.utm.intelligence.ai.api.viewmodel.copilot.CopilotChatPostVm;
import com.utm.intelligence.ai.api.viewmodel.copilot.CopilotChatResponseVm;
import com.utm.intelligence.ai.application.BriefingService;
import com.utm.intelligence.ai.application.CopilotService;
import com.utm.intelligence.demo.api.viewmodel.DemoStateVm;
import com.utm.intelligence.foresight.api.viewmodel.AutoResolutionEventVm;
import com.utm.intelligence.foresight.api.viewmodel.DirectorAdviceVm;
import com.utm.intelligence.foresight.api.viewmodel.ForesightApplyPostVm;
import com.utm.intelligence.foresight.api.viewmodel.ForesightTimelineVm;
import com.utm.intelligence.foresight.api.viewmodel.PredictedConflictVm;
import com.utm.intelligence.foresight.api.viewmodel.ResolutionManeuverVm;
import com.utm.intelligence.foresight.application.ForesightService;
import com.utm.intelligence.shared.model.AdsbResponseClientVm;
import com.utm.intelligence.shared.model.AirspaceCheckPathClientVm;
import com.utm.intelligence.shared.model.DemoFlightLaunchSpec;
import com.utm.intelligence.shared.model.EmergencyPageClientVm;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.GeoJsonRouteVm;
import com.utm.intelligence.shared.model.HubClientVm;
import com.utm.intelligence.shared.model.LaunchedDemoFlightVm;
import com.utm.intelligence.shared.model.MetarReportClientVm;
import com.utm.intelligence.shared.model.NotamResponseClientVm;
import com.utm.intelligence.shared.model.TelemetryClientVm;
import com.utm.intelligence.shared.model.WeatherGoNoGoClientVm;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.List;
import java.util.Locale;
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
                disabledLlmClient = new LlmReasoningClient("", "https://api.anthropic.com", "claude-haiku-4-5-20251001",
                                5000);
                briefingService = IntelligenceTestAssembler.briefingService(interopClient, disabledLlmClient);
                foresightService = IntelligenceTestAssembler.foresightService(interopClient, disabledLlmClient);
                copilotService = IntelligenceTestAssembler.copilotService(interopClient, briefingService, disabledLlmClient);
        }

        @Test
        @DisplayName("BriefingService - aggregates GREEN verdict and deterministic GO assessment when all sections clear")
        void briefingService_whenAllClear_returnsGreenAndGo() {
                FlightClientVm flight = new FlightClientVm(
                                "flt-1", "FLT-VN-001", "drn-1", "hub-sgn", "hub-tdc",
                                "scheduled", 80.0, 100.0, null);
                HubClientVm depHub = new HubClientVm("hub-sgn", "HUB-SGN", "Saigon Central Hub", "ACTIVE", 10.7769,
                                106.7009);
                HubClientVm arrHub = new HubClientVm("hub-tdc", "HUB-TDC", "Thu Duc Hub", "ACTIVE", 10.8500, 106.7700);
                WeatherGoNoGoClientVm wx = new WeatherGoNoGoClientVm(
                                "hub-sgn", "Saigon Central Hub", "GO", 4.2, 6.0, 120, 9999.0, "VFR", "VVTS", List.of());

                when(interopClient.getFlightById("flt-1")).thenReturn(Optional.of(flight));
                when(interopClient.getHubById("hub-sgn")).thenReturn(Optional.of(depHub));
                when(interopClient.getHubById("hub-tdc")).thenReturn(Optional.of(arrHub));
                when(interopClient.getWeatherGoNoGo("hub-sgn")).thenReturn(Optional.of(wx));
                when(interopClient.checkAirspacePath(anyList()))
                                .thenReturn(Optional.of(new AirspaceCheckPathClientVm(true, List.of())));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getNotams()).thenReturn(List.of());

                LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
                FlightBriefingVm briefing;
                FlightAssessmentVm assessment;
                try {
                        briefing = briefingService.getFlightBriefing("flt-1");
                        assessment = briefingService.assessFlight("flt-1");
                } finally {
                        LocaleContextHolder.resetLocaleContext();
                }

                assertThat(briefing.verdict()).isEqualTo("GREEN");
                assertThat(briefing.sections().notam()).containsEntry("messageKey", "BRIEFING_NOTAM_NONE");
                assertThat(briefing.sections().notam()).containsEntry("message", "No active NOTAMs affecting this route");

                assertThat(assessment.ai().decision()).isEqualTo("GO");
                assertThat(assessment.ai().blockingReasons()).isEmpty();
                assertThat(assessment.ai().humanSummary()).contains("All weather, airspace geofence");
                assertThat(assessment.ai().humanSummaryMessage()).isNotNull();
                assertThat(assessment.ai().humanSummaryMessage().code()).isEqualTo("BRIEFING_SUMMARY_CLEAR");
                assertThat(assessment.ai().humanSummaryMessage().params()).containsEntry("flightNumber", "FLT-VN-001");
        }

        @Test
        @DisplayName("AiAssessmentDecisionVm - deserializes 5-key LLM JSON cleanly via CommonJacksonConfig.SHARED_MAPPER")
        void aiAssessmentDecisionVm_deserializesFiveKeyLlmJson() throws Exception {
                String json = """
                                {
                                  "decision": "GO",
                                  "confidence": "high",
                                  "blockingReasons": [],
                                  "conditions": ["Maintain visual observer watch"],
                                  "humanSummary": "All pre-flight safety checks passed."
                                }
                                """;

                AiAssessmentDecisionVm decision = CommonJacksonConfig.SHARED_MAPPER.readValue(
                                json, AiAssessmentDecisionVm.class);

                assertThat(decision.decision()).isEqualTo("GO");
                assertThat(decision.confidence()).isEqualTo("high");
                assertThat(decision.blockingReasons()).isEmpty();
                assertThat(decision.conditions()).containsExactly("Maintain visual observer watch");
                assertThat(decision.humanSummary()).isEqualTo("All pre-flight safety checks passed.");
                assertThat(decision.blockingReasonMessages()).isEmpty();
                assertThat(decision.conditionMessages()).isEmpty();
                assertThat(decision.humanSummaryMessage()).isNull();
        }

        @Test
        @DisplayName("ForesightService - demo scenario predicts 4D CPA conflict and altitude maneuver resolves it")
        void foresightService_demoPredictAdviseAndSimulateResolution() {
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of());
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());

                foresightService.startDemo();
                ForesightTimelineVm timeline = foresightService.predict(600, 5, List.of());

                assertThat(timeline.objects()).hasSize(2);
                assertThat(timeline.predictedConflicts()).hasSize(1);

                PredictedConflictVm conflict = timeline.predictedConflicts().get(0);
                assertThat(conflict.minSeparationM()).isLessThan(150);

                DirectorAdviceVm advice = foresightService.advise(conflict);
                assertThat(advice.source()).isEqualTo("deterministic");
                assertThat(advice.options()).hasSize(4);

                var recommended = advice.options().get(advice.recommendedIndex());
                ResolutionManeuverVm maneuver = new ResolutionManeuverVm(
                                recommended.objectId(),
                                recommended.kind(),
                                recommended.delaySec(),
                                recommended.altitudeDeltaM(),
                                recommended.lateralOffsetM(),
                                recommended.targetSpeedMps());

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
                                        fid, spec.flightNumberPrefix() + "-1001", did, spec.departureHubId(),
                                        "sim-" + fid));
                }).when(interopClient).createAndLaunchDemoFlight(
                                org.mockito.ArgumentMatchers.any(DemoFlightLaunchSpec.class));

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

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(f1, f2));
                when(interopClient.getLatestTelemetryByFlight("flt-demo-1")).thenReturn(Optional.empty());
                when(interopClient.getLatestTelemetryByFlight("flt-demo-2")).thenReturn(Optional.empty());
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getFlightById("flt-demo-2")).thenReturn(Optional.of(f2));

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
                assertThat(advice.options()).hasSize(4);

                for (var opt : advice.options()) {
                        ForesightTimelineVm simulated = foresightService.predict(600, 10, List.of(
                                        new ResolutionManeuverVm(opt.objectId(), opt.kind(), opt.delaySec(),
                                                        opt.altitudeDeltaM(), opt.lateralOffsetM(),
                                                        opt.targetSpeedMps())));
                        assertThat(simulated.predictedConflicts())
                                        .as("Simulated option %s should clear all predicted conflicts", opt.kind())
                                        .isEmpty();
                }

                var altOpt = advice.options().get(1);
                assertThat(altOpt.kind()).isEqualTo("altitude");
                ForesightTimelineVm afterApply = foresightService.applyResolution(new ForesightApplyPostVm(
                                new ResolutionManeuverVm(altOpt.objectId(), altOpt.kind(), altOpt.delaySec(),
                                                altOpt.altitudeDeltaM(), altOpt.lateralOffsetM(),
                                                altOpt.targetSpeedMps()),
                                cpa.id(), 300, 5));
                assertThat(afterApply.predictedConflicts()).isEmpty();
                assertThat(afterApply.scheduledManeuvers()).hasSize(1);
                assertThat(afterApply.scheduledManeuvers().getFirst().status()).isEqualTo("ARMED");
                assertThat(afterApply.scheduledManeuvers().getFirst().activatesInSec()).isPositive();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-demo-2"),
                                org.mockito.ArgumentMatchers.eq("flt-demo-2"),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());

                var afterReset = foresightService.resetDemo();
                assertThat(afterReset.active()).isFalse();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.atLeastOnce())
                                .cleanupDemoScenario(org.mockito.ArgumentMatchers.anyCollection(),
                                                org.mockito.ArgumentMatchers.anyMap());
        }

        @Test
        @DisplayName("ForesightService - Auto-ATC stays advisory >120s, counts down 120s..50s, fires at TCPA <=50s floor, and avoids duplicate firing")
        void foresightService_autoResolveCountdownAndWatchdog_executesRecommendedManeuverOnTimeout() {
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
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(far1, far2));
                when(interopClient.getLatestTelemetryByFlight("flt-far-1")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-far-1", "drn-far-1", 10.7700, 106.7000, 100.0, 15.0, 90.0,
                                                0.0)));
                when(interopClient.getLatestTelemetryByFlight("flt-far-2")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-far-2", "drn-far-2", 10.7400, 106.7300, 100.0, 15.0, 0.0,
                                                0.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());

                ForesightTimelineVm farTimeline = foresightService.predict(600, 10, List.of());
                assertThat(farTimeline.autoResolveEnabled()).isTrue();
                assertThat(farTimeline.predictedConflicts()).hasSize(1);
                assertThat(farTimeline.predictedConflicts().getFirst().timeToConflictSec()).isGreaterThan(120);
                assertThat(farTimeline.predictedConflicts().getFirst().autoResolveInSec()).isNull();

                foresightService.evaluateAutoDeconflictionTick();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never())
                                .sendDroneCommand(org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyInt(),
                                                org.mockito.ArgumentMatchers.anyMap());

                FlightClientVm mid1 = new FlightClientVm(
                                "flt-mid-1", "FL-MID-1", "drn-mid-1", "hub-1", "hub-2",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.6996, 10.7700, 100.0),
                                                List.of(106.7400, 10.7700, 100.0))));
                FlightClientVm mid2 = new FlightClientVm(
                                "flt-mid-2", "FL-MID-2", "drn-mid-2", "hub-3", "hub-4",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7120, 10.7579, 100.0),
                                                List.of(106.7120, 10.8000, 100.0))));
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(mid1, mid2));
                when(interopClient.getLatestTelemetryByFlight("flt-mid-1")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-mid-1", "drn-mid-1", 10.7700, 106.6996, 100.0, 15.0, 90.0,
                                                0.0)));
                when(interopClient.getLatestTelemetryByFlight("flt-mid-2")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-mid-2", "drn-mid-2", 10.7579, 106.7120, 100.0, 15.0, 0.0,
                                                0.0)));

                ForesightTimelineVm midTimeline = foresightService.predict(600, 10, List.of());
                assertThat(midTimeline.predictedConflicts()).hasSize(1);
                PredictedConflictVm midConflict = midTimeline.predictedConflicts().getFirst();
                assertThat(midConflict.timeToConflictSec()).isGreaterThan(50).isLessThanOrEqualTo(120);
                assertThat(midConflict.autoResolveInSec()).isEqualTo(midConflict.timeToConflictSec() - 50);

                foresightService.evaluateAutoDeconflictionTick();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never())
                                .sendDroneCommand(org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyInt(),
                                                org.mockito.ArgumentMatchers.anyMap());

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
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(near1, near2));
                when(interopClient.getFlightById("flt-near-1")).thenReturn(Optional.of(near1));
                when(interopClient.getLatestTelemetryByFlight("flt-near-1")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-near-1", "drn-near-1", 10.7700, 106.7000, 100.0, 15.0, 90.0,
                                                0.0)));
                when(interopClient.getLatestTelemetryByFlight("flt-near-2")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-near-2", "drn-near-2", 10.7660, 106.7040, 100.0, 15.0, 0.0,
                                                0.0)));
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

                foresightService.evaluateAutoDeconflictionTick();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).resolveConflictsForFlight(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.nullable(String.class),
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
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(near1, near2));
                when(interopClient.getFlightById("flt-fail-1")).thenReturn(Optional.of(near1));
                when(interopClient.getLatestTelemetryByFlight("flt-fail-1")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-fail-1", "drn-fail-1", 10.7700, 106.7000, 100.0, 15.0, 90.0,
                                                0.0)));
                when(interopClient.getLatestTelemetryByFlight("flt-fail-2")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-fail-2", "drn-fail-2", 10.7660, 106.7040, 100.0, 15.0, 0.0,
                                                0.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(false);

                org.assertj.core.api.Assertions.assertThatThrownBy(() -> foresightService.applyResolution(
                                new ForesightApplyPostVm(
                                                new ResolutionManeuverVm("flight:flt-fail-1", "altitude", null, -50.0,
                                                                null),
                                                "pc-flight:flt-fail-1::flight:flt-fail-2", 300, 10)))
                                .isInstanceOf(IllegalStateException.class);

                foresightService.evaluateAutoDeconflictionTick();
                ForesightTimelineVm afterFailedTick = foresightService.predict(300, 10, List.of());
                assertThat(afterFailedTick.predictedConflicts()).hasSize(1);
                assertThat(afterFailedTick.lastAutoResolution()).isNull();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).resolveConflictsForFlight(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.nullable(String.class),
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
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(near1, near2));
                when(interopClient.getLatestTelemetryByFlight("flt-dis-1")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-dis-1", "drn-dis-1", 10.7700, 106.7000, 100.0, 15.0, 90.0,
                                                0.0)));
                when(interopClient.getLatestTelemetryByFlight("flt-dis-2")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-dis-2", "drn-dis-2", 10.7660, 106.7040, 100.0, 15.0, 0.0,
                                                0.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());

                var cfg = foresightService.setAutoResolveEnabled(false);
                assertThat(cfg.enabled()).isFalse();

                ForesightTimelineVm timeline = foresightService.predict(300, 10, List.of());
                assertThat(timeline.autoResolveEnabled()).isFalse();
                assertThat(timeline.predictedConflicts()).hasSize(1);
                assertThat(timeline.predictedConflicts().getFirst().autoResolveInSec()).isNull();

                foresightService.evaluateAutoDeconflictionTick();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never())
                                .sendDroneCommand(org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyInt(),
                                                org.mockito.ArgumentMatchers.anyMap());
        }

        @Test
        @DisplayName("ForesightService - LLM advisor refines wording/ranking without overriding physics-verified parameters")
        void foresightService_adviseWithMockedLlm_preservesPhysicsVerifiedParameters() {
                LlmReasoningClient mockLlm = org.mockito.Mockito.mock(LlmReasoningClient.class);
                when(mockLlm.isEnabled()).thenReturn(true);
                ForesightService aiForesight = IntelligenceTestAssembler.foresightService(interopClient, mockLlm);

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of());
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
                var mapper = new ObjectMapper();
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
                assertThat(advice.options()).hasSize(4);
                assertThat(advice.options().get(0).label()).isEqualTo("AI Hold Clearance");
                assertThat(advice.options().get(0).kind()).isEqualTo("hold");
                assertThat(advice.options().get(0).delaySec()).isNotNull();
                assertThat(advice.options().get(1).kind()).isEqualTo("altitude");
                assertThat(advice.options().get(1).altitudeDeltaM()).isNotNull();
                aiForesight.resetDemo();
        }

        @Test
        @DisplayName("ForesightService - Auto-ATC reuses cached AI intent with fresh physics without a second LLM call")
        void foresightService_autoResolveReusesCachedAiIntentWithFreshPhysicsWithoutSecondLlmCall() {
                LlmReasoningClient mockLlm = org.mockito.Mockito.mock(LlmReasoningClient.class);
                when(mockLlm.isEnabled()).thenReturn(true);
                ForesightService aiForesight = IntelligenceTestAssembler.foresightService(interopClient, mockLlm);

                FlightClientVm near1 = new FlightClientVm(
                                "flt-ai-1", "FL-AI-1", "drn-ai-1", "hub-1", "hub-2",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7200, 10.7700, 100.0))));
                FlightClientVm near2 = new FlightClientVm(
                                "flt-ai-2", "FL-AI-2", "drn-ai-2", "hub-3", "hub-4",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7040, 10.7660, 100.0),
                                                List.of(106.7040, 10.7860, 100.0))));
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(near1, near2));
                when(interopClient.getFlightById("flt-ai-1")).thenReturn(Optional.of(near1));
                when(interopClient.getLatestTelemetryByFlight("flt-ai-1")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-ai-1", "drn-ai-1", 10.7700, 106.7000, 100.0, 15.0, 90.0,
                                                0.0)));
                when(interopClient.getLatestTelemetryByFlight("flt-ai-2")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-ai-2", "drn-ai-2", 10.7660, 106.7040, 100.0, 15.0, 0.0,
                                                0.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                String holdRecommendedJson = """
                                {
                                  "summary": "AI recommends holding secondary drone.",
                                  "cause": "Converging crossing corridor.",
                                  "recommendedIndex": 0,
                                  "options": [
                                    {"index": 0, "label": "Hold Clear", "rationale": "Preserves cruise altitude.", "sideEffects": "Minor delay"}
                                  ]
                                }
                                """;
                var mapper = new ObjectMapper();
                org.mockito.Mockito.doAnswer(inv -> {
                        Class<?> targetClass = inv.getArgument(2);
                        return Optional.of(mapper.readValue(holdRecommendedJson, targetClass));
                }).when(mockLlm).generateStructuredJson(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.any(),
                                org.mockito.ArgumentMatchers.anyInt());

                PredictedConflictVm cpa = aiForesight.predict(300, 10, List.of()).predictedConflicts().getFirst();
                DirectorAdviceVm advice = aiForesight.advise(cpa);
                assertThat(advice.source()).isEqualTo("ai");
                assertThat(advice.recommendedIndex()).isZero();
                assertThat(advice.options().get(0).kind()).isEqualTo("hold");

                aiForesight.evaluateAutoDeconflictionTick();

                org.mockito.Mockito.verify(mockLlm, org.mockito.Mockito.times(1)).generateStructuredJson(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.any(),
                                org.mockito.ArgumentMatchers.anyInt());
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-ai-1"),
                                org.mockito.ArgumentMatchers.eq("flt-ai-1"),
                                org.mockito.ArgumentMatchers.eq("HOVER"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.anyMap());
                ForesightTimelineVm afterAuto = aiForesight.predict(300, 10, List.of());
                assertThat(afterAuto.lastAutoResolution()).isNotNull();
                assertThat(afterAuto.lastAutoResolution().kind()).isEqualTo("hold");
        }

        @Test
        @DisplayName("ForesightService - Auto-ATC without prior AI advice skips LLM and uses deterministic physics")
        void foresightService_autoResolveWithoutPriorAiAdvice_skipsLlmAndUsesDeterministicPhysics() {
                LlmReasoningClient mockLlm = org.mockito.Mockito.mock(LlmReasoningClient.class);
                ForesightService aiForesight = IntelligenceTestAssembler.foresightService(interopClient, mockLlm);

                FlightClientVm near1 = new FlightClientVm(
                                "flt-noai-1", "FL-NOAI-1", "drn-noai-1", "hub-1", "hub-2",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7200, 10.7700, 100.0))));
                FlightClientVm near2 = new FlightClientVm(
                                "flt-noai-2", "FL-NOAI-2", "drn-noai-2", "hub-3", "hub-4",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7040, 10.7660, 100.0),
                                                List.of(106.7040, 10.7860, 100.0))));
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(near1, near2));
                when(interopClient.getFlightById("flt-noai-1")).thenReturn(Optional.of(near1));
                when(interopClient.getLatestTelemetryByFlight("flt-noai-1")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-noai-1", "drn-noai-1", 10.7700, 106.7000, 100.0, 15.0, 90.0,
                                                0.0)));
                when(interopClient.getLatestTelemetryByFlight("flt-noai-2")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-noai-2", "drn-noai-2", 10.7660, 106.7040, 100.0, 15.0, 0.0,
                                                0.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                aiForesight.evaluateAutoDeconflictionTick();

                org.mockito.Mockito.verifyNoInteractions(mockLlm);
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-noai-1"),
                                org.mockito.ArgumentMatchers.eq("flt-noai-1"),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.anyMap());
                ForesightTimelineVm afterAuto = aiForesight.predict(300, 10, List.of());
                assertThat(afterAuto.lastAutoResolution()).isNotNull();
                assertThat(afterAuto.lastAutoResolution().kind()).isEqualTo("altitude");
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
        @DisplayName("Client ViewModels - deserializes weather-ais ADS-B, NOTAM, and emergency page aliases cleanly")
        void clientViewModels_deserializesUpstreamAliasesCorrectly() throws Exception {
                var mapper = new ObjectMapper();
                var adsb = mapper.readValue(
                                """
                                                {"count":1,"aircraft":[{"hex":"888123","callsign":"HVN214","latitude":10.82,"longitude":106.66,
                                                  "altitudeFt":3000.0,"groundSpeedKt":180.0,"headingDeg":250.0,"verticalRateFpm":-500.0,"onGround":false}]}
                                                """,
                                AdsbResponseClientVm.class);
                assertThat(adsb.total()).isEqualTo(1);
                assertThat(adsb.aircraft().get(0).lat()).isEqualTo(10.82);
                assertThat(adsb.aircraft().get(0).lon()).isEqualTo(106.66);
                assertThat(adsb.aircraft().get(0).trackDeg()).isEqualTo(250.0);

                var notams = mapper.readValue(
                                """
                                                {"count":1,"notams":[{"id":"N1","icao":"VVTS","subject":"Prohibited area","severity":"critical",
                                                  "latitude":10.82,"longitude":106.65,"radiusNm":2.0,"lowerLimitM":0.0,"upperLimitM":1200.0,
                                                  "validFrom":"2026-11-24T00:00:00Z","text":"VIP TFR"}]}
                                                """,
                                NotamResponseClientVm.class);
                assertThat(notams.total()).isEqualTo(1);
                assertThat(notams.items()).hasSize(1);
                assertThat(notams.items().get(0).significance()).isEqualTo("critical");
                assertThat(notams.items().get(0).effectiveLowerFt()).isEqualTo(0);

                var emPage = mapper.readValue(
                                """
                                                {"data":[{"id":"inc-1","incidentNumber":"EMG-001","emergencyType":"battery_critical",
                                                  "severity":"critical","status":"active","message":"Low battery","droneId":"drn-1"}],"total":1}
                                                """,
                                EmergencyPageClientVm.class);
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

                double curLat = 10.77092;
                double curLon = 106.72045;
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(cornerFlight));
                when(interopClient.getLatestTelemetryByFlight("flt-corner-1")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-corner-1", "drn-corner-1", curLat, curLon, 100.0, 16.0, 32.0,
                                                0.0)));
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
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(f1));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-batch-1", "drn-batch-1", 10.7700, 106.7000, 100.0, 15.0,
                                                90.0, 0.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());

                ForesightTimelineVm timeline = foresightService.predict(120, 10, List.of());

                assertThat(timeline.objects()).hasSize(1);
                org.mockito.Mockito.verify(interopClient).getActiveTelemetry();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never())
                                .getLatestTelemetryByFlight("flt-batch-1");
        }

        @Test
        @DisplayName("ForesightService - 3-UAV Domino check rejects altitude options hitting adjacent altitude layers")
        void foresightService_threeUavDominoConflict_avoidsSecondaryTrafficAndPicksGloballyClearOption() {
                FlightClientVm f1 = new FlightClientVm(
                                "flt-dom-1", "FL-DOM-1", "drn-dom-1", "hub-1", "hub-2",
                                "active", 100.0, 150.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.6996, 10.7700, 100.0),
                                                List.of(106.7400, 10.7700, 100.0))));
                FlightClientVm f2 = new FlightClientVm(
                                "flt-dom-2", "FL-DOM-2", "drn-dom-2", "hub-3", "hub-4",
                                "active", 100.0, 150.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7120, 10.7579, 100.0),
                                                List.of(106.7120, 10.8000, 100.0))));
                FlightClientVm blockerLow = new FlightClientVm(
                                "flt-dom-low", "FL-DOM-LOW", "drn-dom-low", "hub-2", "hub-1",
                                "active", 50.0, 150.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7244, 10.7700, 50.0),
                                                List.of(106.6950, 10.7700, 50.0))));
                FlightClientVm blockerHigh = new FlightClientVm(
                                "flt-dom-high", "FL-DOM-HIGH", "drn-dom-high", "hub-4", "hub-3",
                                "active", 145.0, 150.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7120, 10.7821, 145.0),
                                                List.of(106.7120, 10.7500, 145.0))));

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(f1, f2, blockerLow, blockerHigh));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-dom-1", "drn-dom-1", 10.7700, 106.6996, 100.0, 15.0, 90.0,
                                                0.0, "CRUISE", 85.0),
                                new TelemetryClientVm("flt-dom-2", "drn-dom-2", 10.7579, 106.7120, 100.0, 15.0, 0.0,
                                                0.0, "CRUISE", 85.0),
                                new TelemetryClientVm("flt-dom-low", "drn-dom-low", 10.7700, 106.7244, 50.0, 15.0,
                                                270.0, 0.0, "CRUISE", 85.0),
                                new TelemetryClientVm("flt-dom-high", "drn-dom-high", 10.7821, 106.7120, 145.0, 15.0,
                                                180.0, 0.0, "CRUISE", 85.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());

                ForesightTimelineVm baseline = foresightService.predict(600, 10, List.of());
                assertThat(baseline.predictedConflicts()).hasSize(1);

                PredictedConflictVm cpa = baseline.predictedConflicts().getFirst();
                DirectorAdviceVm advice = foresightService.advise(cpa);

                assertThat(advice.options()).hasSize(4);
                var altOpt = advice.options().get(1);
                assertThat(altOpt.kind()).isEqualTo("altitude");
                assertThat(altOpt.sideEffects()).contains("Domino");

                var recommended = advice.options().get(advice.recommendedIndex());
                assertThat(recommended.kind()).isIn("speed", "lateral", "hold");

                ForesightTimelineVm simulated = foresightService.predict(600, 5, List.of(
                                new ResolutionManeuverVm(recommended.objectId(), recommended.kind(),
                                                recommended.delaySec(), recommended.altitudeDeltaM(),
                                                recommended.lateralOffsetM(),
                                                recommended.targetSpeedMps())));
                assertThat(simulated.predictedConflicts()).isEmpty();
        }

        @Test
        @DisplayName("ForesightService - high METAR wind expands horizontal uncertainty tube to detect marginal 220m passes")
        void foresightService_highMetarWind_expandsUncertaintyTubeAndFlagsMarginalPass() {
                FlightClientVm w1 = new FlightClientVm(
                                "flt-wind-1", "FL-WIND-1", "drn-wind-1", "hub-1", "hub-2",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.700000, 10.770000, 100.0),
                                                List.of(106.770000, 10.770000, 100.0))));
                FlightClientVm w2 = new FlightClientVm(
                                "flt-wind-2", "FL-WIND-2", "drn-wind-2", "hub-2", "hub-1",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.768400, 10.771976, 100.0),
                                                List.of(106.690000, 10.771976, 100.0))));

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(w1, w2));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-wind-1", "drn-wind-1", 10.770000, 106.700000, 100.0, 15.0,
                                                90.0, 0.0),
                                new TelemetryClientVm("flt-wind-2", "drn-wind-2", 10.771976, 106.768400, 100.0, 15.0,
                                                270.0, 0.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());

                ForesightTimelineVm calmTimeline = foresightService.predict(400, 5, List.of());
                assertThat(calmTimeline.predictedConflicts()).isEmpty();

                when(interopClient.getMetarReports()).thenReturn(List.of(
                                new MetarReportClientVm(
                                                "VVTS", 10.818, 106.652, 15.0, 18.0)));

                ForesightTimelineVm windyTimeline = foresightService.predict(400, 5, List.of());
                assertThat(windyTimeline.predictedConflicts()).hasSize(1);
                assertThat(windyTimeline.predictedConflicts().getFirst().timeToConflictSec()).isBetween(200, 300);
                assertThat(windyTimeline.predictedConflicts().getFirst().minSeparationM()).isBetween(215, 225);
        }

        @Test
        @DisplayName("ForesightService - Auto-ATC resolves multiple independent urgent conflict pairs in a single tick")
        void foresightService_autoResolveMultiPairSingleTick_resolvesBothPairsConcurrently() {
                FlightClientVm p1a = new FlightClientVm(
                                "flt-mp-1a", "FL-MP-1A", "drn-mp-1a", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7200, 10.7700, 100.0))));
                FlightClientVm p1b = new FlightClientVm(
                                "flt-mp-1b", "FL-MP-1B", "drn-mp-1b", "hub-3", "hub-4",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7040, 10.7660, 100.0),
                                                List.of(106.7040, 10.7860, 100.0))));
                FlightClientVm p2a = new FlightClientVm(
                                "flt-mp-2a", "FL-MP-2A", "drn-mp-2a", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7500, 10.8200, 100.0),
                                                List.of(106.7700, 10.8200, 100.0))));
                FlightClientVm p2b = new FlightClientVm(
                                "flt-mp-2b", "FL-MP-2B", "drn-mp-2b", "hub-3", "hub-4",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7540, 10.8160, 100.0),
                                                List.of(106.7540, 10.8360, 100.0))));

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(p1a, p1b, p2a, p2b));
                when(interopClient.getFlightById("flt-mp-1a")).thenReturn(Optional.of(p1a));
                when(interopClient.getFlightById("flt-mp-2a")).thenReturn(Optional.of(p2a));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-mp-1a", "drn-mp-1a", 10.7700, 106.7000, 100.0, 15.0, 90.0,
                                                0.0),
                                new TelemetryClientVm("flt-mp-1b", "drn-mp-1b", 10.7660, 106.7040, 100.0, 15.0, 0.0,
                                                0.0),
                                new TelemetryClientVm("flt-mp-2a", "drn-mp-2a", 10.8200, 106.7500, 100.0, 15.0, 90.0,
                                                0.0),
                                new TelemetryClientVm("flt-mp-2b", "drn-mp-2b", 10.8160, 106.7540, 100.0, 15.0, 0.0,
                                                0.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                ForesightTimelineVm beforeTick = foresightService.predict(300, 10, List.of());
                assertThat(beforeTick.predictedConflicts()).hasSize(2);

                foresightService.evaluateAutoDeconflictionTick();

                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(2)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.anyMap());

                ForesightTimelineVm afterTick = foresightService.predict(300, 10, List.of());
                assertThat(afterTick.predictedConflicts()).isEmpty();
        }

        @Test
        @DisplayName("ForesightService - applyResolution extracts partnerFlightId from conflictId and passes real strategy")
        void foresightService_applyResolution_passesPartnerFlightIdAndRealStrategyToConflictBridge() {
                FlightClientVm f1 = new FlightClientVm(
                                "flt-br-1", "FL-BR-1", "drn-br-1", "hub-1", "hub-2",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7200, 10.7700, 100.0))));
                FlightClientVm f2 = new FlightClientVm(
                                "flt-br-2", "FL-BR-2", "drn-br-2", "hub-3", "hub-4",
                                "active", 100.0, 120.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7040, 10.7660, 100.0),
                                                List.of(106.7040, 10.7860, 100.0))));

                when(interopClient.getFlightById("flt-br-1")).thenReturn(Optional.of(f1));
                when(interopClient.getLatestTelemetryByFlight("flt-br-1")).thenReturn(Optional.of(
                                new TelemetryClientVm("flt-br-1", "drn-br-1", 10.7700, 106.7000, 100.0, 15.0, 90.0,
                                                0.0)));
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(f1, f2));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());

                foresightService.applyResolution(new ForesightApplyPostVm(
                                new ResolutionManeuverVm("flight:flt-br-1", "altitude", null, 30.0, null),
                                "pc-flight:flt-br-1::flight:flt-br-2", 300, 10));

                org.mockito.Mockito.verify(interopClient).resolveConflictsForFlight(
                                org.mockito.ArgumentMatchers.eq("flt-br-1"),
                                org.mockito.ArgumentMatchers.eq("flt-br-2"),
                                org.mockito.ArgumentMatchers.eq("altitude_change"),
                                org.mockito.ArgumentMatchers.anyMap());
        }

        @Test
        @DisplayName("IntelligenceInteropClientServiceImpl - filters pairwise matching partner and marks appliedBy=foresight_4d")
        void interopClient_resolveConflictsForFlight_filtersPairwiseAndPartnerAndSetsForesightAppliedBy() {
                var restClient = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.class);
                org.springframework.web.client.RestClient.RequestHeadersUriSpec<?> getUriSpec = org.mockito.Mockito.mock();
                org.springframework.web.client.RestClient.RequestHeadersSpec<?> getHdrSpec = org.mockito.Mockito.mock();
                var getResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);
                var postUriSpec = org.mockito.Mockito
                                .mock(org.springframework.web.client.RestClient.RequestBodyUriSpec.class);
                var postSpec = org.mockito.Mockito
                                .mock(org.springframework.web.client.RestClient.RequestBodySpec.class);
                var postResp = org.mockito.Mockito.mock(org.springframework.web.client.RestClient.ResponseSpec.class);

                var urlCfg = new com.utm.intelligence.infrastructure.config.ServiceUrlConfig();

                var matchConflict = new com.utm.intelligence.shared.model.ConflictClientVm(
                                "c-pair-target", "loss_of_separation", "critical", "DETECTED", "flt-1", "flt-2", null);
                var otherPairConflict = new com.utm.intelligence.shared.model.ConflictClientVm(
                                "c-pair-other", "loss_of_separation", "high", "DETECTED", "flt-1", "flt-3", null);
                var singleFlightConflict = new com.utm.intelligence.shared.model.ConflictClientVm(
                                "c-airspace", "airspace_breach", "high", "DETECTED", "flt-1", null, null);

                org.mockito.Mockito.doReturn(getUriSpec).when(restClient).get();
                org.mockito.Mockito.doReturn(getHdrSpec).when(getUriSpec).uri(org.mockito.ArgumentMatchers.anyString());
                org.mockito.Mockito.doReturn(getResp).when(getHdrSpec).retrieve();
                when(getResp.body(
                                org.mockito.ArgumentMatchers.<org.springframework.core.ParameterizedTypeReference<List<com.utm.intelligence.shared.model.ConflictClientVm>>>any()))
                                .thenReturn(List.of(matchConflict, otherPairConflict, singleFlightConflict));

                org.mockito.Mockito.doReturn(postUriSpec).when(restClient).post();
                org.mockito.Mockito.doReturn(postSpec).when(postUriSpec)
                                .uri(org.mockito.ArgumentMatchers.anyString(),
                                                org.mockito.ArgumentMatchers.anyString());
                org.mockito.Mockito.doReturn(postSpec).when(postSpec).headers(org.mockito.ArgumentMatchers.any());
                org.mockito.Mockito.doReturn(postSpec).when(postSpec).contentType(org.mockito.ArgumentMatchers.any());
                org.mockito.Mockito.doReturn(postSpec).when(postSpec)
                                .body(org.mockito.ArgumentMatchers.any(Object.class));
                org.mockito.Mockito.doReturn(postResp).when(postSpec).retrieve();
                org.mockito.Mockito.doReturn(org.springframework.http.ResponseEntity.ok().build()).when(postResp)
                                .toBodilessEntity();

                var impl = IntelligenceTestAssembler.interopClient(restClient,
                                urlCfg);
                impl.resolveConflictsForFlight("flt-1", "flt-2", "hold", Map.of("durationSeconds", 15));

                org.mockito.Mockito.verify(postUriSpec, org.mockito.Mockito.times(1))
                                .uri("http://conflict:8092/conflict/api/v1/conflicts/{id}/resolve", "c-pair-target");
                org.mockito.Mockito.verify(postUriSpec, org.mockito.Mockito.never())
                                .uri("http://conflict:8092/conflict/api/v1/conflicts/{id}/resolve", "c-pair-other");
                org.mockito.Mockito.verify(postUriSpec, org.mockito.Mockito.never())
                                .uri("http://conflict:8092/conflict/api/v1/conflicts/{id}/resolve", "c-airspace");

                org.mockito.ArgumentCaptor<Map<?, ?>> bodyCaptor = org.mockito.ArgumentCaptor.captor();
                org.mockito.Mockito.verify(postSpec).body(bodyCaptor.capture());
                Map<?, ?> payload = bodyCaptor.getValue();
                assertThat(payload.get("strategy")).isEqualTo("hold");
                assertThat(payload.get("actions")).isInstanceOf(Map.class);
                Map<?, ?> actions = (Map<?, ?>) payload.get("actions");
                assertThat(actions).isNotNull();
                assertThat(actions.get("appliedBy")).isEqualTo("foresight_4d");
                assertThat(actions.get("appliedForesightStrategy")).isEqualTo("hold");
        }

        @Test
        @DisplayName("ForesightService - cached AI intent executes fast path without second LLM call on auto tick")
        void foresightService_cachedAiIntent_executesFastPathOnAutoTick() {
                java.util.concurrent.atomic.AtomicInteger llmCalls = new java.util.concurrent.atomic.AtomicInteger(0);
                LlmReasoningClient countingLlm = new LlmReasoningClient("", "https://mock.local", "test-model", 1000) {
                        @Override
                        public boolean isEnabled() {
                                return true;
                        }

                        @Override
                        public Optional<String> generateText(String systemPrompt, String userPrompt, int maxTokens) {
                                llmCalls.incrementAndGet();
                                return Optional.of(
                                                """
                                                                {
                                                                  "summary": "AI selected lateral avoidance.",
                                                                  "cause": "Converging crossing trajectories.",
                                                                  "recommendedIndex": 2,
                                                                  "options": [
                                                                    {"index": 0, "label": "Hold", "rationale": "Hold position", "sideEffects": "Minor delay"},
                                                                    {"index": 1, "label": "Altitude", "rationale": "Climb corridor", "sideEffects": "Energy draw"},
                                                                    {"index": 2, "label": "Lateral", "rationale": "Lateral bypass", "sideEffects": "Small detour"}
                                                                  ]
                                                                }
                                                                """);
                        }
                };

                ForesightService service = IntelligenceTestAssembler.foresightService(interopClient, countingLlm);
                try {
                        FlightClientVm f1 = new FlightClientVm(
                                        "flt-cache-1", "FL-CACHE-1", "drn-cache-1", "hub-1", "hub-2",
                                        "active", 100.0, 140.0,
                                        new GeoJsonRouteVm("LineString", List.of(
                                                        List.of(106.7000, 10.7700, 100.0),
                                                        List.of(106.7200, 10.7700, 100.0))),
                                        "surveillance");
                        FlightClientVm f2 = new FlightClientVm(
                                        "flt-cache-2", "FL-CACHE-2", "drn-cache-2", "hub-3", "hub-4",
                                        "active", 100.0, 140.0,
                                        new GeoJsonRouteVm("LineString", List.of(
                                                        List.of(106.7040, 10.7660, 100.0),
                                                        List.of(106.7040, 10.7720, 100.0))),
                                        "delivery");

                        when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(f1, f2));
                        when(interopClient.getFlightById("flt-cache-2")).thenReturn(Optional.of(f2));
                        when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                        new TelemetryClientVm("flt-cache-1", "drn-cache-1", 10.7700, 106.7000, 100.0,
                                                        15.0, 90.0, 0.0),
                                        new TelemetryClientVm("flt-cache-2", "drn-cache-2", 10.7660, 106.7040, 100.0,
                                                        15.0, 0.0, 0.0)));
                        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                        when(interopClient.checkAirspacePath(anyList()))
                                        .thenReturn(Optional.of(new AirspaceCheckPathClientVm(true, List.of())));
                        when(interopClient.sendDroneCommand(
                                        org.mockito.ArgumentMatchers.anyString(),
                                        org.mockito.ArgumentMatchers.anyString(),
                                        org.mockito.ArgumentMatchers.anyString(),
                                        org.mockito.ArgumentMatchers.anyInt(),
                                        org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                        ForesightTimelineVm timeline = service.predict(180, 10, List.of());
                        assertThat(timeline.predictedConflicts()).hasSize(1);

                        PredictedConflictVm pc = timeline.predictedConflicts().getFirst();
                        DirectorAdviceVm advice = service.advise(pc);
                        assertThat(advice.source()).isEqualTo("ai");
                        assertThat(advice.recommendedIndex()).isEqualTo(2);
                        assertThat(llmCalls.get()).isEqualTo(1);

                        service.evaluateAutoDeconflictionTick();

                        assertThat(llmCalls.get()).isEqualTo(1);
                        AutoResolutionEventVm event = service.getLastAutoResolution();
                        assertThat(event).isNotNull();
                        assertThat(event.reason()).isEqualTo("cached_ai_intent");
                        assertThat(event.kind()).isEqualTo(advice.options().get(2).kind());
                        org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                        org.mockito.ArgumentMatchers.eq("drn-cache-2"),
                                        org.mockito.ArgumentMatchers.anyString(),
                                        org.mockito.ArgumentMatchers.anyString(),
                                        org.mockito.ArgumentMatchers.eq(1),
                                        org.mockito.ArgumentMatchers.anyMap());
                } finally {
                        service.shutdown();
                }
        }

        @Test
        @DisplayName("ForesightService - multi-UAV auto tick targets unlocked partner without blocking shared high-priority flight")
        void foresightService_multiUavAutoTick_targetsUnlockedPartnerWhenOneLocked() {
                FlightClientVm fltA = new FlightClientVm(
                                "flt-mt-a", "FL-MT-A", "drn-mt-a", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7200, 10.7700, 100.0))),
                                "surveillance");
                FlightClientVm fltB = new FlightClientVm(
                                "flt-mt-b", "FL-MT-B", "drn-mt-b", "hub-3", "hub-4",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7028, 10.7673, 100.0),
                                                List.of(106.7028, 10.7873, 100.0))),
                                "delivery");
                FlightClientVm fltC = new FlightClientVm(
                                "flt-mt-c", "FL-MT-C", "drn-mt-c", "hub-5", "hub-6",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7062, 10.7639, 100.0),
                                                List.of(106.7062, 10.7839, 100.0))),
                                "delivery");

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(fltA, fltB, fltC));
                when(interopClient.getFlightById("flt-mt-b")).thenReturn(Optional.of(fltB));
                when(interopClient.getFlightById("flt-mt-c")).thenReturn(Optional.of(fltC));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-mt-a", "drn-mt-a", 10.7700, 106.7000, 100.0, 15.0, 90.0,
                                                0.0),
                                new TelemetryClientVm("flt-mt-b", "drn-mt-b", 10.7673, 106.7028, 100.0, 15.0, 0.0, 0.0),
                                new TelemetryClientVm("flt-mt-c", "drn-mt-c", 10.7639, 106.7062, 100.0, 15.0, 0.0,
                                                0.0)));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                ForesightTimelineVm beforeTick = foresightService.predict(180, 10, List.of());
                assertThat(beforeTick.predictedConflicts()).hasSize(2);

                foresightService.evaluateAutoDeconflictionTick();

                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-mt-b"),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.anyMap());
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-mt-c"),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.anyMap());
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-mt-a"),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());
        }

        @Test
        @DisplayName("ForesightService - altitude maneuver waits for Clear-of-Conflict before dispatching RESUME")
        void foresightService_altitudeManeuver_resumesOnlyAfterClearOfConflict() {
                java.util.concurrent.atomic.AtomicLong nowMs = new java.util.concurrent.atomic.AtomicLong(
                                1_700_000_000_000L);
                java.time.Clock mutableClock = new java.time.Clock() {
                        @Override
                        public java.time.ZoneId getZone() {
                                return java.time.ZoneOffset.UTC;
                        }

                        @Override
                        public java.time.Clock withZone(java.time.ZoneId zone) {
                                return this;
                        }

                        @Override
                        public java.time.Instant instant() {
                                return java.time.Instant.ofEpochMilli(nowMs.get());
                        }
                };

                ForesightService service = IntelligenceTestAssembler.foresightService(
                                interopClient,
                                disabledLlmClient,
                                com.utm.intelligence.foresight.domain.DynamicUncertaintyModel.defaultModel(),
                                new com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator(),
                                new com.utm.intelligence.foresight.domain.LocalAStarPathfinder(),
                                mutableClock,
                                false);

                FlightClientVm flt1 = new FlightClientVm(
                                "flt-alt-1", "FL-ALT-1", "drn-alt-1", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7300, 10.7700, 100.0))),
                                "delivery");
                FlightClientVm flt2 = new FlightClientVm(
                                "flt-alt-2", "FL-ALT-2", "drn-alt-2", "hub-3", "hub-4",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7100, 10.7700, 100.0),
                                                List.of(106.6800, 10.7700, 100.0))),
                                "delivery");

                TelemetryClientVm initialTel1 = new TelemetryClientVm(
                                "flt-alt-1", "drn-alt-1", 10.7700, 106.7000, 100.0, 16.0, 90.0, 0.0);
                TelemetryClientVm initialTel2 = new TelemetryClientVm(
                                "flt-alt-2", "drn-alt-2", 10.7700, 106.7100, 100.0, 16.0, 270.0, 0.0);
                java.util.concurrent.atomic.AtomicReference<List<TelemetryClientVm>> liveTelemetryRef = new java.util.concurrent.atomic.AtomicReference<>(
                                List.of(initialTel1, initialTel2));

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(flt1, flt2));
                when(interopClient.getFlightById("flt-alt-1")).thenReturn(Optional.of(flt1));
                when(interopClient.getLatestTelemetryByFlight("flt-alt-1")).thenReturn(Optional.of(initialTel1));
                when(interopClient.getActiveTelemetry()).thenAnswer(inv -> liveTelemetryRef.get());
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                long startedAtMs = nowMs.get();
                service.applyResolution(new ForesightApplyPostVm(
                                new ResolutionManeuverVm("flight:flt-alt-1", "altitude", null, -50.0, null),
                                "pc-flight:flt-alt-1::flight:flt-alt-2",
                                240,
                                5));

                org.mockito.Mockito.verify(interopClient).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-alt-1"),
                                org.mockito.ArgumentMatchers.eq("flt-alt-1"),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.eq(Map.of("targetAltitude", 50.0)));
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-alt-1"),
                                org.mockito.ArgumentMatchers.eq("flt-alt-1"),
                                org.mockito.ArgumentMatchers.eq("RESUME"),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());

                nowMs.set(startedAtMs + 10_000L);
                assertThat(service.evaluateScheduledAltitudeResumeNow(
                                "flight:flt-alt-1", "drn-alt-1", "flt-alt-1", "flt-alt-2", 100.0, startedAtMs))
                                .isFalse();

                nowMs.set(startedAtMs + 20_000L);
                liveTelemetryRef.set(List.of(
                                new TelemetryClientVm("flt-alt-1", "drn-alt-1", 10.7700, 106.7035, 50.0, 16.0, 90.0,
                                                0.0),
                                new TelemetryClientVm("flt-alt-2", "drn-alt-2", 10.7700, 106.7065, 100.0, 16.0, 270.0,
                                                0.0)));
                assertThat(service.evaluateScheduledAltitudeResumeNow(
                                "flight:flt-alt-1", "drn-alt-1", "flt-alt-1", "flt-alt-2", 100.0, startedAtMs))
                                .isFalse();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-alt-1"),
                                org.mockito.ArgumentMatchers.eq("flt-alt-1"),
                                org.mockito.ArgumentMatchers.eq("RESUME"),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());

                nowMs.set(startedAtMs + 35_000L);
                liveTelemetryRef.set(List.of(
                                new TelemetryClientVm("flt-alt-1", "drn-alt-1", 10.7700, 106.7065, 50.0, 16.0, 90.0,
                                                0.0),
                                new TelemetryClientVm("flt-alt-2", "drn-alt-2", 10.7700, 106.7035, 100.0, 16.0, 270.0,
                                                0.0)));
                assertThat(service.evaluateScheduledAltitudeResumeNow(
                                "flight:flt-alt-1", "drn-alt-1", "flt-alt-1", "flt-alt-2", 100.0, startedAtMs))
                                .isTrue();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-alt-1"),
                                org.mockito.ArgumentMatchers.eq("flt-alt-1"),
                                org.mockito.ArgumentMatchers.eq("RESUME"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.anyMap());

                assertThat(service.evaluateScheduledAltitudeResumeNow(
                                "flight:flt-alt-1", "drn-alt-1", "flt-alt-1", "flt-alt-2", 100.0, startedAtMs))
                                .isTrue();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-alt-1"),
                                org.mockito.ArgumentMatchers.eq("flt-alt-1"),
                                org.mockito.ArgumentMatchers.eq("RESUME"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.anyMap());
        }

        @Test
        @DisplayName("ForesightService - altitude climb maneuver does not resume before crossing CPA even at ~280m horizontal distance")
        void foresightService_altitudeClimbManeuver_doesNotResumeBeforeCrossingCpaAt280m() {
                java.util.concurrent.atomic.AtomicLong nowMs = new java.util.concurrent.atomic.AtomicLong(
                                1_700_000_000_000L);
                java.time.Clock mutableClock = new java.time.Clock() {
                        @Override
                        public java.time.ZoneId getZone() {
                                return java.time.ZoneOffset.UTC;
                        }

                        @Override
                        public java.time.Clock withZone(java.time.ZoneId zone) {
                                return this;
                        }

                        @Override
                        public java.time.Instant instant() {
                                return java.time.Instant.ofEpochMilli(nowMs.get());
                        }
                };

                ForesightService service = IntelligenceTestAssembler.foresightService(
                                interopClient,
                                disabledLlmClient,
                                com.utm.intelligence.foresight.domain.DynamicUncertaintyModel.defaultModel(),
                                new com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator(),
                                new com.utm.intelligence.foresight.domain.LocalAStarPathfinder(),
                                mutableClock,
                                false);

                FlightClientVm fltClimb2 = new FlightClientVm(
                                "flt-climb-2", "FL-CLIMB-2", "drn-climb-2", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7208, 10.7750, 100.0),
                                                List.of(106.7208, 10.7650, 100.0))),
                                "delivery");
                FlightClientVm fltClimb1 = new FlightClientVm(
                                "flt-climb-1", "FL-CLIMB-1", "drn-climb-1", "hub-3", "hub-4",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7190, 10.7670, 100.0),
                                                List.of(106.7240, 10.7752, 100.0))),
                                "delivery");

                TelemetryClientVm initialTel2 = new TelemetryClientVm(
                                "flt-climb-2", "drn-climb-2", 10.7750, 106.7208, 100.0, 16.0, 180.0, 0.0);
                TelemetryClientVm initialTel1 = new TelemetryClientVm(
                                "flt-climb-1", "drn-climb-1", 10.7670, 106.7190, 100.0, 16.0, 31.0, 0.0);
                java.util.concurrent.atomic.AtomicReference<List<TelemetryClientVm>> liveTelemetryRef = new java.util.concurrent.atomic.AtomicReference<>(
                                List.of(initialTel2, initialTel1));

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(fltClimb2, fltClimb1));
                when(interopClient.getFlightById("flt-climb-2")).thenReturn(Optional.of(fltClimb2));
                when(interopClient.getLatestTelemetryByFlight("flt-climb-2")).thenReturn(Optional.of(initialTel2));
                when(interopClient.getActiveTelemetry()).thenAnswer(inv -> liveTelemetryRef.get());
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                long startedAtMs = nowMs.get();
                service.applyResolution(new ForesightApplyPostVm(
                                new ResolutionManeuverVm("flight:flt-climb-2", "altitude", null, 45.0, null),
                                "pc-flight:flt-climb-1::flight:flt-climb-2",
                                240,
                                5));

                org.mockito.Mockito.verify(interopClient).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-climb-2"),
                                org.mockito.ArgumentMatchers.eq("flt-climb-2"),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.eq(Map.of("targetAltitude", 145.0)));

                nowMs.set(startedAtMs + 20_000L);
                liveTelemetryRef.set(List.of(
                                new TelemetryClientVm("flt-climb-2", "drn-climb-2", 10.7730, 106.7208, 145.0, 16.0,
                                                180.0, 0.0),
                                new TelemetryClientVm("flt-climb-1", "drn-climb-1", 10.7707, 106.7198, 100.0, 16.0,
                                                31.0, 0.0)));
                assertThat(service.evaluateScheduledAltitudeResumeNow(
                                "flight:flt-climb-2", "drn-climb-2", "flt-climb-2", "flt-climb-1", 100.0, startedAtMs))
                                .isFalse();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-climb-2"),
                                org.mockito.ArgumentMatchers.eq("flt-climb-2"),
                                org.mockito.ArgumentMatchers.eq("RESUME"),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());

                nowMs.set(startedAtMs + 40_000L);
                liveTelemetryRef.set(List.of(
                                new TelemetryClientVm("flt-climb-2", "drn-climb-2", 10.7685, 106.7208, 145.0, 16.0,
                                                180.0, 0.0),
                                new TelemetryClientVm("flt-climb-1", "drn-climb-1", 10.7730, 106.7212, 100.0, 16.0,
                                                31.0, 0.0)));
                assertThat(service.evaluateScheduledAltitudeResumeNow(
                                "flight:flt-climb-2", "drn-climb-2", "flt-climb-2", "flt-climb-1", 100.0, startedAtMs))
                                .isTrue();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-climb-2"),
                                org.mockito.ArgumentMatchers.eq("flt-climb-2"),
                                org.mockito.ArgumentMatchers.eq("RESUME"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.anyMap());
        }

        @Test
        @DisplayName("ForesightService - 4D altitude forecast (simulate & post-apply) clears CPA at 145m and returns to 100m afterward")
        void foresightService_altitudeForecastFrames_returnToCruiseAltitudeAfterClearingConflict() {
                java.util.concurrent.atomic.AtomicLong nowMs = new java.util.concurrent.atomic.AtomicLong(
                                1_700_000_500_000L);
                java.time.Clock mutableClock = new java.time.Clock() {
                        @Override
                        public java.time.ZoneId getZone() {
                                return java.time.ZoneOffset.UTC;
                        }

                        @Override
                        public java.time.Clock withZone(java.time.ZoneId zone) {
                                return this;
                        }

                        @Override
                        public java.time.Instant instant() {
                                return java.time.Instant.ofEpochMilli(nowMs.get());
                        }
                };

                ForesightService service = IntelligenceTestAssembler.foresightService(
                                interopClient,
                                disabledLlmClient,
                                com.utm.intelligence.foresight.domain.DynamicUncertaintyModel.defaultModel(),
                                new com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator(),
                                new com.utm.intelligence.foresight.domain.LocalAStarPathfinder(),
                                mutableClock,
                                false);

                FlightClientVm fltRet2 = new FlightClientVm(
                                "flt-ret-2", "FL-RET-2", "drn-ret-2", "hub-1", "hub-2",
                                "active", 100.0, 200.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7208, 10.7800, 100.0),
                                                List.of(106.7208, 10.7600, 100.0))),
                                "delivery");
                FlightClientVm fltRet1 = new FlightClientVm(
                                "flt-ret-1", "FL-RET-1", "drn-ret-1", "hub-3", "hub-4",
                                "active", 100.0, 200.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7155, 10.7630, 100.0),
                                                List.of(106.7261, 10.7790, 100.0))),
                                "delivery");

                TelemetryClientVm telRet2 = new TelemetryClientVm(
                                "flt-ret-2", "drn-ret-2", 10.7800, 106.7208, 100.0, 16.0, 180.0, 0.0, "AUTONOMOUS");
                TelemetryClientVm telRet1 = new TelemetryClientVm(
                                "flt-ret-1", "drn-ret-1", 10.7630, 106.7155, 100.0, 16.0, 31.0, 0.0, "AUTONOMOUS");
                java.util.concurrent.atomic.AtomicReference<List<TelemetryClientVm>> liveTelemetryRef = new java.util.concurrent.atomic.AtomicReference<>(
                                List.of(telRet2, telRet1));

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(fltRet2, fltRet1));
                when(interopClient.getFlightById("flt-ret-2")).thenReturn(Optional.of(fltRet2));
                when(interopClient.getLatestTelemetryByFlight("flt-ret-2")).thenReturn(Optional.of(telRet2));
                when(interopClient.getActiveTelemetry()).thenAnswer(inv -> liveTelemetryRef.get());
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                ForesightTimelineVm simulated = service.predict(300, 10, List.of(
                                new ResolutionManeuverVm("flight:flt-ret-2", "altitude", null, 45.0, null)));
                assertThat(simulated.predictedConflicts()).isEmpty();
                List<Double> simAlts = simulated.frames().stream()
                                .map(frame -> frame.objects().stream()
                                                .filter(o -> "flight:flt-ret-2".equals(o.id()))
                                                .findFirst()
                                                .orElseThrow()
                                                .altitudeM())
                                .toList();
                assertThat(simAlts.get(6)).isCloseTo(145.0, org.assertj.core.data.Offset.offset(0.1));
                assertThat(simAlts.get(12)).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.1));

                ForesightTimelineVm applied = service.applyResolution(new ForesightApplyPostVm(
                                new ResolutionManeuverVm("flight:flt-ret-2", "altitude", null, 45.0, null),
                                "pc-flight:flt-ret-1::flight:flt-ret-2",
                                300,
                                10));
                assertThat(applied.predictedConflicts()).isEmpty();
                assertThat(applied.scheduledManeuvers()).hasSize(1);
                assertThat(applied.scheduledManeuvers().getFirst().status()).isEqualTo("ARMED");
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-ret-2"),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());

                long activateDeadlineMs = nowMs.get() + 40_000L;
                nowMs.set(nowMs.get() + 33_000L);
                liveTelemetryRef.set(List.of(
                                new TelemetryClientVm("flt-ret-2", "drn-ret-2", 10.7752, 106.7208, 100.0, 16.0, 180.0,
                                                0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-ret-1", "drn-ret-1", 10.7670, 106.7181, 100.0, 16.0, 31.0,
                                                0.0, "AUTONOMOUS")));
                assertThat(service.evaluateScheduledAltitudeActivationNow(
                                "flight:flt-ret-2", "drn-ret-2", "flt-ret-2", "flt-ret-1",
                                145.0, 100.0, 36, activateDeadlineMs)).isTrue();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-ret-2"),
                                org.mockito.ArgumentMatchers.eq("flt-ret-2"),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.eq(Map.of("targetAltitude", 145.0)));

                nowMs.set(nowMs.get() + 4_000L);
                liveTelemetryRef.set(List.of(
                                new TelemetryClientVm(
                                                "flt-ret-2", "drn-ret-2", 10.7746, 106.7208, 116.0, 16.0, 180.0, 4.0,
                                                "AUTONOMOUS"),
                                new TelemetryClientVm(
                                                "flt-ret-1", "drn-ret-1", 10.7675, 106.7184, 100.0, 16.0, 31.0, 0.0,
                                                "AUTONOMOUS")));
                ForesightTimelineVm postApply = service.predict(300, 10, List.of());
                assertThat(postApply.predictedConflicts()).isEmpty();
                assertThat(postApply.scheduledManeuvers()).hasSize(1);
                assertThat(postApply.scheduledManeuvers().getFirst().status()).isEqualTo("EXECUTING");
                List<Double> liveForecastAlts = postApply.frames().stream()
                                .map(frame -> frame.objects().stream()
                                                .filter(o -> "flight:flt-ret-2".equals(o.id()))
                                                .findFirst()
                                                .orElseThrow()
                                                .altitudeM())
                                .toList();
                assertThat(liveForecastAlts.getFirst()).isCloseTo(116.0, org.assertj.core.data.Offset.offset(0.1));
                assertThat(liveForecastAlts.get(3)).isCloseTo(145.0, org.assertj.core.data.Offset.offset(0.1));
                assertThat(liveForecastAlts.get(10)).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.1));
        }

        @Test
        @DisplayName("ForesightService - advise during initial pad takeoff uses planned cruise altitude instead of 8m takeoff height")
        void foresightService_adviseDuringEarlyTakeoff_usesCruiseAltitudeBaseForTargetLabel() {
                FlightClientVm f1 = new FlightClientVm(
                                "flt-to-1", "FL-TO-1", "drn-to-1", "hub-d1", "hub-td",
                                "active", 100.0, 160.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7009, 10.7769, 0.0),
                                                List.of(106.7205, 10.7705, 100.0),
                                                List.of(106.7710, 10.8490, 0.0))));
                FlightClientVm f2 = new FlightClientVm(
                                "flt-to-2", "FL-TO-2", "drn-to-2", "hub-tt", "hub-d7",
                                "active", 100.0, 160.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7350, 10.7850, 0.0),
                                                List.of(106.7205, 10.7705, 100.0),
                                                List.of(106.7210, 10.7290, 0.0))));

                TelemetryClientVm tel1 = new TelemetryClientVm(
                                "flt-to-1", "drn-to-1", 10.7769, 106.7009, 8.0, 0.0, 45.0, 3.5, "TAKEOFF");
                TelemetryClientVm tel2 = new TelemetryClientVm(
                                "flt-to-2", "drn-to-2", 10.7850, 106.7350, 8.0, 0.0, 225.0, 3.5, "TAKEOFF");

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(f1, f2));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(tel1, tel2));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());

                ForesightTimelineVm timeline = foresightService.predict(300, 10, List.of());
                assertThat(timeline.predictedConflicts()).hasSize(1);

                DirectorAdviceVm advice = foresightService.advise(timeline.predictedConflicts().getFirst());
                var altOpt = advice.options().stream()
                                .filter(o -> "altitude".equals(o.kind()))
                                .findFirst()
                                .orElseThrow();

                assertThat(altOpt.label()).doesNotContain("58m");
                assertThat(altOpt.label()).containsAnyOf("50m", "145m");
        }

        @Test
        @DisplayName("ForesightService - early altitude apply arms on 100m corridor and dispatches SET_ALTITUDE only inside tactical lead window")
        void foresightService_earlyAltitudeApply_armsAtCruiseAndDispatchesOnlyInsideTacticalLeadWindow() {
                java.util.concurrent.atomic.AtomicLong nowMs = new java.util.concurrent.atomic.AtomicLong(
                                1_700_001_000_000L);
                java.time.Clock mutableClock = new java.time.Clock() {
                        @Override
                        public java.time.ZoneId getZone() {
                                return java.time.ZoneOffset.UTC;
                        }

                        @Override
                        public java.time.Clock withZone(java.time.ZoneId zone) {
                                return this;
                        }

                        @Override
                        public java.time.Instant instant() {
                                return java.time.Instant.ofEpochMilli(nowMs.get());
                        }
                };

                ForesightService service = IntelligenceTestAssembler.foresightService(
                                interopClient,
                                disabledLlmClient,
                                com.utm.intelligence.foresight.domain.DynamicUncertaintyModel.defaultModel(),
                                new com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator(),
                                new com.utm.intelligence.foresight.domain.LocalAStarPathfinder(),
                                mutableClock,
                                false);

                FlightClientVm flt2 = new FlightClientVm(
                                "flt-arm-2", "FL-ARM-2", "drn-arm-2", "hub-1", "hub-2",
                                "active", 100.0, 260.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7350, 10.7850, 100.0),
                                                List.of(106.72053, 10.77047, 100.0),
                                                List.of(106.7210, 10.7290, 100.0))),
                                "delivery");
                FlightClientVm flt1 = new FlightClientVm(
                                "flt-arm-1", "FL-ARM-1", "drn-arm-1", "hub-3", "hub-4",
                                "active", 100.0, 260.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7009, 10.7769, 100.0),
                                                List.of(106.72053, 10.77047, 100.0),
                                                List.of(106.7710, 10.8490, 100.0))),
                                "delivery");

                TelemetryClientVm startTel2 = new TelemetryClientVm(
                                "flt-arm-2", "drn-arm-2", 10.7850, 106.7350, 100.0, 16.0, 224.0, 0.0, "AUTONOMOUS");
                TelemetryClientVm startTel1 = new TelemetryClientVm(
                                "flt-arm-1", "drn-arm-1", 10.7769, 106.7009, 100.0, 16.0, 109.0, 0.0, "AUTONOMOUS");
                java.util.concurrent.atomic.AtomicReference<List<TelemetryClientVm>> liveTelRef = new java.util.concurrent.atomic.AtomicReference<>(
                                List.of(startTel2, startTel1));

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(flt2, flt1));
                when(interopClient.getFlightById("flt-arm-2")).thenReturn(Optional.of(flt2));
                when(interopClient.getLatestTelemetryByFlight("flt-arm-2")).thenReturn(Optional.of(startTel2));
                when(interopClient.getActiveTelemetry()).thenAnswer(inv -> liveTelRef.get());
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                long appliedAtMs = nowMs.get();
                ForesightTimelineVm afterApply = service.applyResolution(new ForesightApplyPostVm(
                                new ResolutionManeuverVm("flight:flt-arm-2", "altitude", null, -50.0, null),
                                "pc-flight:flt-arm-1::flight:flt-arm-2",
                                300,
                                10));

                assertThat(afterApply.predictedConflicts()).isEmpty();
                assertThat(afterApply.scheduledManeuvers()).hasSize(1);
                var armedItem = afterApply.scheduledManeuvers().getFirst();
                assertThat(armedItem.kind()).isEqualTo("altitude");
                assertThat(armedItem.status()).isEqualTo("ARMED");
                assertThat(armedItem.targetAltitudeM()).isEqualTo(50.0);
                assertThat(armedItem.returnCruiseAltM()).isEqualTo(100.0);
                assertThat(armedItem.activatesInSec()).isGreaterThan(60);

                List<Double> armedAlts = afterApply.frames().stream()
                                .map(fr -> fr.objects().stream()
                                                .filter(o -> "flight:flt-arm-2".equals(o.id()))
                                                .findFirst().orElseThrow().altitudeM())
                                .toList();
                assertThat(armedAlts.get(0)).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.1));
                assertThat(armedAlts.get(4)).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.1));
                assertThat(armedAlts.get(14)).isCloseTo(50.0, org.assertj.core.data.Offset.offset(0.1));
                assertThat(armedAlts.get(20)).isCloseTo(100.0, org.assertj.core.data.Offset.offset(0.1));

                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-arm-2"),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());

                long activateAtMs = appliedAtMs + (armedItem.activatesInSec() * 1000L);
                nowMs.set(appliedAtMs + 60_000L);
                liveTelRef.set(List.of(
                                new TelemetryClientVm("flt-arm-2", "drn-arm-2", 10.7788, 106.7288, 100.0, 16.0, 224.0,
                                                0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-arm-1", "drn-arm-1", 10.7741, 106.7094, 100.0, 16.0, 109.0,
                                                0.0, "AUTONOMOUS")));
                assertThat(service.evaluateScheduledAltitudeActivationNow(
                                "flight:flt-arm-2", "drn-arm-2", "flt-arm-2", "flt-arm-1",
                                50.0, 100.0, 39, activateAtMs)).isFalse();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-arm-2"),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());

                nowMs.set(appliedAtMs + 108_000L);
                liveTelRef.set(List.of(
                                new TelemetryClientVm("flt-arm-2", "drn-arm-2", 10.7737, 106.7238, 100.0, 16.0, 224.0,
                                                0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-arm-1", "drn-arm-1", 10.7719, 106.7161, 100.0, 16.0, 109.0,
                                                0.0, "AUTONOMOUS")));
                assertThat(service.evaluateScheduledAltitudeActivationNow(
                                "flight:flt-arm-2", "drn-arm-2", "flt-arm-2", "flt-arm-1",
                                50.0, 100.0, 39, activateAtMs)).isTrue();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-arm-2"),
                                org.mockito.ArgumentMatchers.eq("flt-arm-2"),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.eq(Map.of("targetAltitude", 50.0)));

                ForesightTimelineVm afterExec = service.predict(300, 10, List.of());
                assertThat(afterExec.scheduledManeuvers()).hasSize(1);
                assertThat(afterExec.scheduledManeuvers().getFirst().status()).isEqualTo("EXECUTING");
        }

        @Test
        @DisplayName("ForesightService - armed tactical altitude disarms cleanly if partner flight cancels before trigger window")
        void foresightService_armedAltitudeManeuver_cancelsCleanlyIfConflictDisappears() {
                java.util.concurrent.atomic.AtomicLong nowMs = new java.util.concurrent.atomic.AtomicLong(
                                1_700_002_000_000L);
                java.time.Clock mutableClock = new java.time.Clock() {
                        @Override
                        public java.time.ZoneId getZone() {
                                return java.time.ZoneOffset.UTC;
                        }

                        @Override
                        public java.time.Clock withZone(java.time.ZoneId zone) {
                                return this;
                        }

                        @Override
                        public java.time.Instant instant() {
                                return java.time.Instant.ofEpochMilli(nowMs.get());
                        }
                };

                ForesightService service = IntelligenceTestAssembler.foresightService(
                                interopClient,
                                disabledLlmClient,
                                com.utm.intelligence.foresight.domain.DynamicUncertaintyModel.defaultModel(),
                                new com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator(),
                                new com.utm.intelligence.foresight.domain.LocalAStarPathfinder(),
                                mutableClock,
                                false);

                FlightClientVm flt2 = new FlightClientVm(
                                "flt-dis-2", "FL-DIS-2", "drn-dis-2", "hub-1", "hub-2",
                                "active", 100.0, 260.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7350, 10.7850, 100.0),
                                                List.of(106.72053, 10.77047, 100.0),
                                                List.of(106.7210, 10.7290, 100.0))),
                                "delivery");
                FlightClientVm flt1 = new FlightClientVm(
                                "flt-dis-1", "FL-DIS-1", "drn-dis-1", "hub-3", "hub-4",
                                "active", 100.0, 260.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7009, 10.7769, 100.0),
                                                List.of(106.72053, 10.77047, 100.0),
                                                List.of(106.7710, 10.8490, 100.0))),
                                "delivery");

                TelemetryClientVm startTel2 = new TelemetryClientVm(
                                "flt-dis-2", "drn-dis-2", 10.7850, 106.7350, 100.0, 16.0, 224.0, 0.0, "AUTONOMOUS");
                TelemetryClientVm startTel1 = new TelemetryClientVm(
                                "flt-dis-1", "drn-dis-1", 10.7769, 106.7009, 100.0, 16.0, 109.0, 0.0, "AUTONOMOUS");

                java.util.concurrent.atomic.AtomicReference<List<FlightClientVm>> activeFlightsRef = new java.util.concurrent.atomic.AtomicReference<>(
                                List.of(flt2, flt1));
                java.util.concurrent.atomic.AtomicReference<List<TelemetryClientVm>> activeTelRef = new java.util.concurrent.atomic.AtomicReference<>(
                                List.of(startTel2, startTel1));

                when(interopClient.getFlights("active,diverted", null)).thenAnswer(inv -> activeFlightsRef.get());
                when(interopClient.getFlightById("flt-dis-2")).thenReturn(Optional.of(flt2));
                when(interopClient.getLatestTelemetryByFlight("flt-dis-2")).thenReturn(Optional.of(startTel2));
                when(interopClient.getActiveTelemetry()).thenAnswer(inv -> activeTelRef.get());
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());

                ForesightTimelineVm afterApply = service.applyResolution(new ForesightApplyPostVm(
                                new ResolutionManeuverVm("flight:flt-dis-2", "altitude", null, -50.0, null),
                                "pc-flight:flt-dis-1::flight:flt-dis-2",
                                300,
                                10));
                assertThat(afterApply.scheduledManeuvers()).hasSize(1);
                assertThat(afterApply.scheduledManeuvers().getFirst().status()).isEqualTo("ARMED");

                long activateAtMs = nowMs.get() + 100_000L;
                activeFlightsRef.set(List.of(flt2));
                activeTelRef.set(List.of(startTel2));
                nowMs.set(nowMs.get() + 20_000L);
                assertThat(service.evaluateScheduledAltitudeActivationNow(
                                "flight:flt-dis-2", "drn-dis-2", "flt-dis-2", "flt-dis-1",
                                50.0, 100.0, 39, activateAtMs)).isFalse();
                nowMs.set(nowMs.get() + 2_000L);
                assertThat(service.evaluateScheduledAltitudeActivationNow(
                                "flight:flt-dis-2", "drn-dis-2", "flt-dis-2", "flt-dis-1",
                                50.0, 100.0, 39, activateAtMs)).isTrue();

                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap());
                assertThat(service.predict(300, 10, List.of()).scheduledManeuvers()).isEmpty();
        }

        @Test
        @DisplayName("ForesightService - urgent altitude apply inside tactical lead window dispatches SET_ALTITUDE immediately")
        void foresightService_urgentAltitudeApply_insideLeadWindow_dispatchesImmediately() {
                FlightClientVm fltUrg2 = new FlightClientVm(
                                "flt-urg-2", "FL-URG-2", "drn-urg-2", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7040, 10.7660, 100.0),
                                                List.of(106.7040, 10.7860, 100.0))),
                                "delivery");
                FlightClientVm fltUrg1 = new FlightClientVm(
                                "flt-urg-1", "FL-URG-1", "drn-urg-1", "hub-3", "hub-4",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7200, 10.7700, 100.0))),
                                "delivery");

                TelemetryClientVm telUrg2 = new TelemetryClientVm(
                                "flt-urg-2", "drn-urg-2", 10.7660, 106.7040, 100.0, 15.0, 0.0, 0.0, "AUTONOMOUS");
                TelemetryClientVm telUrg1 = new TelemetryClientVm(
                                "flt-urg-1", "drn-urg-1", 10.7700, 106.7000, 100.0, 15.0, 90.0, 0.0, "AUTONOMOUS");

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(fltUrg2, fltUrg1));
                when(interopClient.getFlightById("flt-urg-2")).thenReturn(Optional.of(fltUrg2));
                when(interopClient.getLatestTelemetryByFlight("flt-urg-2")).thenReturn(Optional.of(telUrg2));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(telUrg2, telUrg1));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                ForesightTimelineVm applied = foresightService.applyResolution(new ForesightApplyPostVm(
                                new ResolutionManeuverVm("flight:flt-urg-2", "altitude", null, -50.0, null),
                                "pc-flight:flt-urg-1::flight:flt-urg-2",
                                180,
                                5));

                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq("drn-urg-2"),
                                org.mockito.ArgumentMatchers.eq("flt-urg-2"),
                                org.mockito.ArgumentMatchers.eq("SET_ALTITUDE"),
                                org.mockito.ArgumentMatchers.eq(1),
                                org.mockito.ArgumentMatchers.eq(Map.of("targetAltitude", 50.0)));
                assertThat(applied.predictedConflicts()).isEmpty();
                assertThat(applied.scheduledManeuvers()).hasSize(1);
                assertThat(applied.scheduledManeuvers().getFirst().status()).isEqualTo("EXECUTING");
                foresightService.resetDemo();
        }

        @Test
        @DisplayName("ForesightService - early detection recommends speed adjustment, dispatches CONFIGURE, and restores cruise speed after clear of conflict")
        void foresightService_earlyDetection_recommendsSpeedAdjustmentAndRestoresAfterClearOfConflict() {
                java.util.concurrent.atomic.AtomicLong nowMs = new java.util.concurrent.atomic.AtomicLong(
                                1_700_003_000_000L);
                java.time.Clock mutableClock = new java.time.Clock() {
                        @Override
                        public java.time.ZoneId getZone() {
                                return java.time.ZoneOffset.UTC;
                        }

                        @Override
                        public java.time.Clock withZone(java.time.ZoneId zone) {
                                return this;
                        }

                        @Override
                        public java.time.Instant instant() {
                                return java.time.Instant.ofEpochMilli(nowMs.get());
                        }
                };

                ForesightService service = IntelligenceTestAssembler.foresightService(
                                interopClient,
                                disabledLlmClient,
                                com.utm.intelligence.foresight.domain.DynamicUncertaintyModel.defaultModel(),
                                new com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator(),
                                new com.utm.intelligence.foresight.domain.LocalAStarPathfinder(),
                                mutableClock,
                                false);

                FlightClientVm flt2 = new FlightClientVm(
                                "flt-spd-2", "FL-DEMO-FS2-SPD", "drn-spd-2", "hub-1", "hub-2",
                                "active", 100.0, 260.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7350, 10.7850, 100.0),
                                                List.of(106.72053, 10.77047, 100.0),
                                                List.of(106.7210, 10.7290, 100.0))),
                                "delivery");
                FlightClientVm flt1 = new FlightClientVm(
                                "flt-spd-1", "FL-DEMO-FS1-SPD", "drn-spd-1", "hub-3", "hub-4",
                                "active", 100.0, 260.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7009, 10.7769, 100.0),
                                                List.of(106.72053, 10.77047, 100.0),
                                                List.of(106.7710, 10.8490, 100.0))),
                                "delivery");

                TelemetryClientVm startTel2 = new TelemetryClientVm(
                                "flt-spd-2", "drn-spd-2", 10.7850, 106.7350, 100.0, 16.0, 224.0, 0.0, "AUTONOMOUS");
                TelemetryClientVm startTel1 = new TelemetryClientVm(
                                "flt-spd-1", "drn-spd-1", 10.7769, 106.7009, 100.0, 16.0, 109.0, 0.0, "AUTONOMOUS");
                java.util.concurrent.atomic.AtomicReference<List<TelemetryClientVm>> liveTelRef = new java.util.concurrent.atomic.AtomicReference<>(
                                List.of(startTel2, startTel1));

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(flt2, flt1));
                org.mockito.Mockito.lenient().when(interopClient.getFlightById("flt-spd-2"))
                                .thenReturn(Optional.of(flt2));
                org.mockito.Mockito.lenient().when(interopClient.getFlightById("flt-spd-1"))
                                .thenReturn(Optional.of(flt1));
                org.mockito.Mockito.lenient().when(interopClient.getLatestTelemetryByFlight("flt-spd-2"))
                                .thenReturn(Optional.of(startTel2));
                org.mockito.Mockito.lenient().when(interopClient.getLatestTelemetryByFlight("flt-spd-1"))
                                .thenReturn(Optional.of(startTel1));
                when(interopClient.getActiveTelemetry()).thenAnswer(inv -> liveTelRef.get());
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                ForesightTimelineVm baseline = service.predict(300, 10, List.of());
                assertThat(baseline.predictedConflicts()).hasSize(1);
                PredictedConflictVm cpa = baseline.predictedConflicts().getFirst();

                DirectorAdviceVm advice = service.advise(cpa);
                assertThat(advice.options()).hasSize(4);
                var recommended = advice.options().get(advice.recommendedIndex());
                assertThat(recommended.kind()).isEqualTo("speed");
                assertThat(recommended.targetSpeedMps()).isBetween(6.0, 14.0);

                String targetObjectId = recommended.objectId();
                boolean isFlt1 = "flight:flt-spd-1".equals(targetObjectId);
                String targetFlightId = isFlt1 ? "flt-spd-1" : "flt-spd-2";
                String targetDroneId = isFlt1 ? "drn-spd-1" : "drn-spd-2";
                String partnerFlightId = isFlt1 ? "flt-spd-2" : "flt-spd-1";

                long startedAtMs = nowMs.get();
                ForesightTimelineVm applied = service.applyResolution(new ForesightApplyPostVm(
                                new ResolutionManeuverVm(targetObjectId, "speed", recommended.delaySec(),
                                                null, null, recommended.targetSpeedMps()),
                                cpa.id(),
                                300,
                                10));

                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq(targetDroneId),
                                org.mockito.ArgumentMatchers.eq(targetFlightId),
                                org.mockito.ArgumentMatchers.eq("CONFIGURE"),
                                org.mockito.ArgumentMatchers.eq(2),
                                org.mockito.ArgumentMatchers.argThat(params -> params != null
                                                && recommended.targetSpeedMps().equals(params.get("targetSpeedMps"))));
                assertThat(applied.predictedConflicts()).isEmpty();
                assertThat(applied.scheduledManeuvers()).hasSize(1);
                assertThat(applied.scheduledManeuvers().getFirst().kind()).isEqualTo("speed");
                assertThat(applied.scheduledManeuvers().getFirst().status()).isEqualTo("EXECUTING");
                assertThat(applied.scheduledManeuvers().getFirst().returnCruiseSpeedMps()).isEqualTo(16.0);

                nowMs.set(startedAtMs + 60_000L);
                liveTelRef.set(List.of(
                                new TelemetryClientVm("flt-spd-2", "drn-spd-2", 10.7797, 106.7297, 100.0,
                                                isFlt1 ? 16.0 : recommended.targetSpeedMps(), 224.0, 0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-spd-1", "drn-spd-1", 10.7741, 106.7094, 100.0,
                                                isFlt1 ? recommended.targetSpeedMps() : 16.0, 109.0, 0.0,
                                                "AUTONOMOUS")));
                assertThat(service.evaluateScheduledSpeedRestoreNow(
                                targetObjectId, targetDroneId, targetFlightId, partnerFlightId, 16.0, startedAtMs))
                                .isFalse();

                nowMs.set(startedAtMs + 165_000L);
                liveTelRef.set(List.of(
                                new TelemetryClientVm("flt-spd-2", "drn-spd-2", 10.7640, 106.7207, 100.0,
                                                isFlt1 ? 16.0 : recommended.targetSpeedMps(), 179.0, 0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-spd-1", "drn-spd-1", 10.7705, 106.7205, 100.0,
                                                isFlt1 ? recommended.targetSpeedMps() : 16.0, 32.0, 0.0,
                                                "AUTONOMOUS")));
                assertThat(service.evaluateScheduledSpeedRestoreNow(
                                targetObjectId, targetDroneId, targetFlightId, partnerFlightId, 16.0, startedAtMs))
                                .isTrue();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).sendDroneCommand(
                                org.mockito.ArgumentMatchers.eq(targetDroneId),
                                org.mockito.ArgumentMatchers.eq(targetFlightId),
                                org.mockito.ArgumentMatchers.eq("CONFIGURE"),
                                org.mockito.ArgumentMatchers.eq(2),
                                org.mockito.ArgumentMatchers.eq(Map.of("targetSpeedMps", 16.0, "speed", 16.0)));
        }

        @Test
        @DisplayName("ForesightService - short TCPA or head-on corridor does not pick speed over vertical altitude clearance")
        void foresightService_headOnOrShortTcpa_doesNotPreferSpeedOverAltitude() {
                FlightClientVm h1 = new FlightClientVm(
                                "flt-ho-1", "FL-HO-1", "drn-ho-1", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7300, 10.7700, 100.0))),
                                "delivery");
                FlightClientVm h2 = new FlightClientVm(
                                "flt-ho-2", "FL-HO-2", "drn-ho-2", "hub-2", "hub-1",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7250, 10.7700, 100.0),
                                                List.of(106.6950, 10.7700, 100.0))),
                                "delivery");

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(h1, h2));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-ho-1", "drn-ho-1", 10.7700, 106.7000, 100.0, 16.0, 90.0, 0.0,
                                                "AUTONOMOUS"),
                                new TelemetryClientVm("flt-ho-2", "drn-ho-2", 10.7700, 106.7250, 100.0, 16.0, 270.0,
                                                0.0, "AUTONOMOUS")));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());

                ForesightTimelineVm timeline = foresightService.predict(300, 10, List.of());
                assertThat(timeline.predictedConflicts()).hasSize(1);
                DirectorAdviceVm advice = foresightService.advise(timeline.predictedConflicts().getFirst());
                assertThat(advice.options()).hasSize(4);
                assertThat(advice.options().get(advice.recommendedIndex()).kind()).isEqualTo("altitude");
        }

        @Test
        @DisplayName("ForesightService - deterministic advise emits English defaults and FORESIGHT_* LocalizedMessageVm codes under Vietnamese locale")
        void foresightService_adviseUnderVietnameseLocale_returnsEnglishDefaultsAndStructuredMessages() {
                FlightClientVm c1 = new FlightClientVm(
                                "flt-vi-1", "FL-VI-1", "drn-vi-1", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7300, 10.7700, 100.0))),
                                "delivery");
                FlightClientVm c2 = new FlightClientVm(
                                "flt-vi-2", "FL-VI-2", "drn-vi-2", "hub-2", "hub-1",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7250, 10.7700, 100.0),
                                                List.of(106.6950, 10.7700, 100.0))),
                                "delivery");

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(c1, c2));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-vi-1", "drn-vi-1", 10.7700, 106.7000, 100.0, 16.0, 90.0, 0.0,
                                                "AUTONOMOUS"),
                                new TelemetryClientVm("flt-vi-2", "drn-vi-2", 10.7700, 106.7250, 100.0, 16.0, 270.0,
                                                0.0, "AUTONOMOUS")));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());

                LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
                try {
                        ForesightTimelineVm timeline = foresightService.predict(300, 10, List.of());
                        assertThat(timeline.predictedConflicts()).hasSize(1);
                        DirectorAdviceVm advice = foresightService.advise(timeline.predictedConflicts().getFirst());

                        assertThat(advice.source()).isEqualTo("deterministic");
                        assertThat(advice.summary()).startsWith("Predicted separation loss");
                        assertThat(advice.summaryMessage()).isNotNull();
                        assertThat(advice.summaryMessage().code()).startsWith("FORESIGHT_ADVICE_SUMMARY");
                        assertThat(advice.causeMessage()).isNotNull();
                        assertThat(advice.causeMessage().code()).isEqualTo("FORESIGHT_CAUSE_HEAD_ON");
                        assertThat(advice.options()).hasSize(4);
                        assertThat(advice.options()).allSatisfy(opt -> {
                                assertThat(opt.labelMessage()).isNotNull();
                                assertThat(opt.labelMessage().code()).startsWith("FORESIGHT_OPT_");
                                assertThat(opt.rationaleMessage()).isNotNull();
                                assertThat(opt.rationaleMessage().code()).startsWith("FORESIGHT_OPT_");
                                assertThat(opt.sideEffectsMessage()).isNotNull();
                                assertThat(opt.sideEffectsMessage().code()).startsWith("FORESIGHT_OPT_");
                        });
                } finally {
                        LocaleContextHolder.resetLocaleContext();
                }
        }
        @Test
        @DisplayName("ForesightService - idle watchdog skips ADS-B and prediction when no active or diverted UAV flights exist")
        void foresightService_idleWatchdog_skipsAdsbWhenNoUavFlights() {
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of());

                foresightService.evaluateAutoDeconflictionTick();

                org.mockito.Mockito.verify(interopClient).getFlights("active,diverted", null);
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).getAdsbAircraft();
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.never()).getActiveTelemetry();
        }

        @Test
        @DisplayName("CopilotService - deterministic weather turn reuses fetched hubs instead of calling getAllHubs twice")
        void copilotService_weatherPrompt_fetchesHubsOnce() {
                HubClientVm hub = new HubClientVm("3fa85f64-5717-4562-b3fc-2c963f66afa6", "HUB-SGN", "Saigon Central", "ACTIVE", 10.77, 106.70);
                WeatherGoNoGoClientVm wx = new WeatherGoNoGoClientVm(hub.id(), hub.name(), "GO", 3.0, 5.0, 90, 9999.0, "VFR", "VVTS", List.of());
                when(interopClient.getAllHubs()).thenReturn(List.of(hub));
                when(interopClient.getWeatherGoNoGo(hub.id())).thenReturn(Optional.of(wx));

                CopilotChatResponseVm res = copilotService.chat(new CopilotChatPostVm(List.of(
                                new ChatMessageVm("user", "Check weather at HUB-SGN"))));

                assertThat(res.toolTrace()).hasSize(1);
                org.mockito.Mockito.verify(interopClient, org.mockito.Mockito.times(1)).getAllHubs();
        }

        @Test
        @DisplayName("ForesightService - continuous analytical sub-interval CPA catches 10s-step fast head-on collision without tunneling")
        void foresightService_coarse10sStepHeadOnFastUavs_detectsSubIntervalCpaWithoutTunneling() {
                FlightClientVm eastFast = new FlightClientVm(
                                "flt-tunnel-1", "FL-TUN-1", "drn-tun-1", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7200, 10.7700, 100.0))),
                                "delivery");
                FlightClientVm westFast = new FlightClientVm(
                                "flt-tunnel-2", "FL-TUN-2", "drn-tun-2", "hub-2", "hub-1",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.702288, 10.7700, 100.0),
                                                List.of(106.6820, 10.7700, 100.0))),
                                "delivery");

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(eastFast, westFast));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-tunnel-1", "drn-tun-1", 10.7700, 106.7000, 100.0, 25.0, 90.0, 0.0,
                                                "AUTONOMOUS"),
                                new TelemetryClientVm("flt-tunnel-2", "drn-tun-2", 10.7700, 106.702288, 100.0, 25.0, 270.0, 0.0,
                                                "AUTONOMOUS")));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());

                ForesightTimelineVm timeline = foresightService.predict(60, 10, List.of());

                assertThat(timeline.predictedConflicts()).hasSize(1);
                PredictedConflictVm conflict = timeline.predictedConflicts().getFirst();
                assertThat(conflict.minSeparationM()).isLessThan(20);
                assertThat(conflict.timeToConflictSec()).isBetween(4, 6);
        }

        @Test
        @DisplayName("ForesightService - single-agent delta advise matches full multi-UAV prediction and never clamps failed clearance up to 150m")
        void foresightService_multiUavAdviseDeltaEquivalence_andUnclampedFailedSep() {
                FlightClientVm f1 = new FlightClientVm(
                                "flt-eq-1", "FL-EQ-1", "drn-eq-1", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7300, 10.7700, 100.0))),
                                "delivery");
                FlightClientVm f2 = new FlightClientVm(
                                "flt-eq-2", "FL-EQ-2", "drn-eq-2", "hub-3", "hub-4",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7100, 10.7600, 100.0),
                                                List.of(106.7100, 10.7900, 100.0))),
                                "delivery");
                FlightClientVm f3DominoBlocker = new FlightClientVm(
                                "flt-eq-3", "FL-EQ-3", "drn-eq-3", "hub-5", "hub-6",
                                "active", 50.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7100, 10.7600, 50.0),
                                                List.of(106.7100, 10.7900, 50.0))),
                                "delivery");
                FlightClientVm f4Distant = new FlightClientVm(
                                "flt-eq-4", "FL-EQ-4", "drn-eq-4", "hub-7", "hub-8",
                                "active", 90.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7600, 10.8200, 90.0),
                                                List.of(106.7800, 10.8200, 90.0))),
                                "delivery");
                FlightClientVm f5Distant = new FlightClientVm(
                                "flt-eq-5", "FL-EQ-5", "drn-eq-5", "hub-8", "hub-7",
                                "active", 90.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.6400, 10.7100, 90.0),
                                                List.of(106.6600, 10.7100, 90.0))),
                                "delivery");

                when(interopClient.getFlights("active,diverted", null))
                                .thenReturn(List.of(f1, f2, f3DominoBlocker, f4Distant, f5Distant));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-eq-1", "drn-eq-1", 10.7700, 106.7000, 100.0, 15.0, 90.0, 0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-eq-2", "drn-eq-2", 10.7600, 106.7100, 100.0, 15.0, 0.0, 0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-eq-3", "drn-eq-3", 10.7600, 106.7100, 50.0, 15.0, 0.0, 0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-eq-4", "drn-eq-4", 10.8200, 106.7600, 90.0, 15.0, 90.0, 0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-eq-5", "drn-eq-5", 10.7100, 106.6400, 90.0, 15.0, 90.0, 0.0, "AUTONOMOUS")));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());

                ForesightTimelineVm baseline = foresightService.predict(300, 5, List.of());
                assertThat(baseline.predictedConflicts()).hasSize(1);

                DirectorAdviceVm advice = foresightService.advise(baseline.predictedConflicts().getFirst());
                var recommended = advice.options().get(advice.recommendedIndex());
                ForesightTimelineVm fullVerify = foresightService.predict(300, 5, List.of(
                                new ResolutionManeuverVm(
                                                recommended.objectId(),
                                                recommended.kind(),
                                                recommended.delaySec(),
                                                recommended.altitudeDeltaM(),
                                                recommended.lateralOffsetM(),
                                                recommended.targetSpeedMps())));
                assertThat(fullVerify.predictedConflicts()).isEmpty();

                FlightClientVm headOnA = new FlightClientVm(
                                "flt-tight-1", "FL-TG-1", "drn-tg-1", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7000, 10.7700, 100.0),
                                                List.of(106.7300, 10.7700, 100.0))),
                                "delivery");
                FlightClientVm headOnB = new FlightClientVm(
                                "flt-tight-2", "FL-TG-2", "drn-tg-2", "hub-2", "hub-1",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7240, 10.7700, 100.0),
                                                List.of(106.6940, 10.7700, 100.0))),
                                "delivery");
                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(headOnA, headOnB));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-tight-1", "drn-tg-1", 10.7700, 106.7000, 100.0, 16.0, 90.0, 0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-tight-2", "drn-tg-2", 10.7700, 106.7240, 100.0, 16.0, 270.0, 0.0, "AUTONOMOUS")));

                ForesightTimelineVm headOnTimeline = foresightService.predict(300, 5, List.of());
                assertThat(headOnTimeline.predictedConflicts()).hasSize(1);
                assertThat(headOnTimeline.predictedConflicts().getFirst().timeToConflictSec()).isGreaterThan(55);
                DirectorAdviceVm headOnAdvice = foresightService.advise(headOnTimeline.predictedConflicts().getFirst());
                var speedOption = headOnAdvice.options().stream()
                                .filter(o -> "speed".equals(o.kind()))
                                .findFirst()
                                .orElseThrow();
                assertThat(speedOption.rationaleMessage()).isNotNull();
                assertThat(speedOption.rationaleMessage().params()).containsKey("sepM");
                assertThat(((Number) speedOption.rationaleMessage().params().get("sepM")).intValue())
                                .isLessThan(150);
        }

        @Test
        @SuppressWarnings("unchecked")
        @DisplayName("ForesightService - cached AI speed intent is invalidated once TCPA enters <=55s regime")
        void foresightService_cachedAiSpeedIntent_invalidatesWhenTcpaDropsIntoHardFloorRegime() {
                LlmReasoningClient mockLlm = org.mockito.Mockito.mock(LlmReasoningClient.class);
                when(mockLlm.isEnabled()).thenReturn(true);
                when(mockLlm.generateStructuredJson(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.any(Class.class),
                                org.mockito.ArgumentMatchers.anyInt()))
                                .thenAnswer(inv -> {
                                        Class<?> targetType = inv.getArgument(2);
                                        String json = """
                                                        {
                                                          "summary": "AI recommends speed pacing.",
                                                          "cause": "Converging crossing.",
                                                          "recommendedIndex": 3,
                                                          "options": []
                                                        }
                                                        """;
                                        return Optional.of(CommonJacksonConfig.SHARED_MAPPER.readValue(json, targetType));
                                });
                ForesightService aiService = IntelligenceTestAssembler.foresightService(interopClient, mockLlm);

                FlightClientVm c1 = new FlightClientVm(
                                "flt-cache-1", "FL-CA-1", "drn-ca-1", "hub-1", "hub-2",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.6950, 10.7700, 100.0),
                                                List.of(106.7350, 10.7700, 100.0))),
                                "delivery");
                FlightClientVm c2 = new FlightClientVm(
                                "flt-cache-2", "FL-CA-2", "drn-ca-2", "hub-3", "hub-4",
                                "active", 100.0, 140.0,
                                new GeoJsonRouteVm("LineString", List.of(
                                                List.of(106.7100, 10.7550, 100.0),
                                                List.of(106.7100, 10.7950, 100.0))),
                                "delivery");

                when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(c1, c2));
                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-cache-1", "drn-ca-1", 10.7700, 106.6980, 100.0, 16.0, 90.0, 0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-cache-2", "drn-ca-2", 10.7580, 106.7100, 100.0, 16.0, 0.0, 0.0, "AUTONOMOUS")));
                when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                when(interopClient.getMetarReports()).thenReturn(List.of());

                ForesightTimelineVm earlyTimeline = aiService.predict(300, 10, List.of());
                assertThat(earlyTimeline.predictedConflicts()).hasSize(1);
                assertThat(earlyTimeline.predictedConflicts().getFirst().timeToConflictSec()).isGreaterThan(55);

                DirectorAdviceVm aiAdvice = aiService.advise(earlyTimeline.predictedConflicts().getFirst());
                assertThat(aiAdvice.source()).isEqualTo("ai");
                assertThat(aiAdvice.options().get(aiAdvice.recommendedIndex()).kind()).isEqualTo("speed");

                when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                new TelemetryClientVm("flt-cache-1", "drn-ca-1", 10.7700, 106.7055, 100.0, 16.0, 90.0, 0.0, "AUTONOMOUS"),
                                new TelemetryClientVm("flt-cache-2", "drn-ca-2", 10.7655, 106.7100, 100.0, 16.0, 0.0, 0.0, "AUTONOMOUS")));
                when(interopClient.getFlightById("flt-cache-1")).thenReturn(Optional.of(c1));
                when(interopClient.sendDroneCommand(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.anyInt(),
                                org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                aiService.evaluateAutoDeconflictionTick();

                ForesightTimelineVm afterTick = aiService.predict(300, 10, List.of());
                assertThat(afterTick.lastAutoResolution()).isNotNull();
                assertThat(afterTick.lastAutoResolution().kind()).isNotEqualTo("speed");
                assertThat(afterTick.lastAutoResolution().reason()).isEqualTo("hard_tcpa_floor");
        }

        @Test
        @DisplayName("ForesightService - evicts stale altitude override when live telemetry actively returns toward cruise")
        void foresightService_staleAltitudeOverride_evictsWhenTelemetryActivelyReturnsToCruise() {
                java.util.concurrent.atomic.AtomicLong nowMs = new java.util.concurrent.atomic.AtomicLong(
                                1_700_000_000_000L);
                java.time.Clock mutableClock = new java.time.Clock() {
                        @Override
                        public java.time.ZoneId getZone() {
                                return java.time.ZoneOffset.UTC;
                        }

                        @Override
                        public java.time.Clock withZone(java.time.ZoneId zone) {
                                return this;
                        }

                        @Override
                        public java.time.Instant instant() {
                                return java.time.Instant.ofEpochMilli(nowMs.get());
                        }
                };

                ForesightService service = IntelligenceTestAssembler.foresightService(
                                interopClient,
                                disabledLlmClient,
                                com.utm.intelligence.foresight.domain.DynamicUncertaintyModel.defaultModel(),
                                new com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator(),
                                new com.utm.intelligence.foresight.domain.LocalAStarPathfinder(),
                                mutableClock,
                                false);
                try {
                        FlightClientVm f1 = new FlightClientVm(
                                        "flt-stale-1", "FL-STALE-1", "drn-stale-1", "hub-1", "hub-2",
                                        "active", 100.0, 140.0,
                                        new GeoJsonRouteVm("LineString", List.of(
                                                        List.of(106.7000, 10.7700, 100.0),
                                                        List.of(106.7300, 10.7700, 100.0))),
                                        "delivery");

                        java.util.concurrent.atomic.AtomicReference<TelemetryClientVm> telRef = new java.util.concurrent.atomic.AtomicReference<>(
                                        new TelemetryClientVm("flt-stale-1", "drn-stale-1", 10.7700, 106.7000,
                                                        100.0, 15.0, 90.0, 0.0, "AUTONOMOUS"));

                        when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(f1));
                        when(interopClient.getFlightById("flt-stale-1")).thenReturn(Optional.of(f1));
                        when(interopClient.getLatestTelemetryByFlight("flt-stale-1"))
                                        .thenAnswer(inv -> Optional.of(telRef.get()));
                        when(interopClient.getActiveTelemetry()).thenAnswer(inv -> List.of(telRef.get()));
                        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                        when(interopClient.getMetarReports()).thenReturn(List.of());
                        when(interopClient.sendDroneCommand(
                                        org.mockito.ArgumentMatchers.anyString(),
                                        org.mockito.ArgumentMatchers.anyString(),
                                        org.mockito.ArgumentMatchers.anyString(),
                                        org.mockito.ArgumentMatchers.anyInt(),
                                        org.mockito.ArgumentMatchers.anyMap())).thenReturn(true);

                        service.applyResolution(new ForesightApplyPostVm(
                                        new ResolutionManeuverVm("flight:flt-stale-1", "altitude", null, -50.0, null),
                                        "pc-flight:flt-stale-1::flight:flt-other",
                                        120,
                                        10));

                        nowMs.addAndGet(35_000L);
                        telRef.set(new TelemetryClientVm(
                                        "flt-stale-1", "drn-stale-1", 10.7700, 106.7050,
                                        70.0, 15.0, 90.0, 3.5, "AUTONOMOUS"));

                        ForesightTimelineVm timeline = service.predict(60, 10, List.of());
                        assertThat(timeline.objects()).hasSize(1);
                        assertThat(timeline.objects().getFirst().verticalSpeedMps()).isGreaterThan(0.0);
                        assertThat(timeline.frames().get(2).objects().getFirst().altitudeM()).isGreaterThan(90.0);
                } finally {
                        service.shutdown();
                }
        }

        @Test
        @DisplayName("ForesightService - verifies return leg airspace safety on single-waypoint lateral bypass")
        void foresightService_lateralBypass_checksReturnLegAirspaceSafetyOnSingleDestination() {
                ForesightService service = IntelligenceTestAssembler.foresightService(interopClient, disabledLlmClient);
                try {
                        FlightClientVm f1 = new FlightClientVm(
                                        "flt-retleg-1", "FL-RET-1", "drn-ret-1", "hub-1", "hub-2",
                                        "active", 100.0, 140.0,
                                        new GeoJsonRouteVm("LineString", List.of(
                                                        List.of(106.7000, 10.7700, 100.0),
                                                        List.of(106.7200, 10.7700, 100.0))),
                                        "delivery");
                        FlightClientVm f2 = new FlightClientVm(
                                        "flt-retleg-2", "FL-RET-2", "drn-ret-2", "hub-2", "hub-1",
                                        "active", 100.0, 140.0,
                                        new GeoJsonRouteVm("LineString", List.of(
                                                        List.of(106.7200, 10.7700, 100.0),
                                                        List.of(106.7000, 10.7700, 100.0))),
                                        "delivery");

                        when(interopClient.getFlights("active,diverted", null)).thenReturn(List.of(f1, f2));
                        when(interopClient.getActiveTelemetry()).thenReturn(List.of(
                                        new TelemetryClientVm("flt-retleg-1", "drn-ret-1", 10.7700, 106.7000,
                                                        100.0, 15.0, 90.0, 0.0, "AUTONOMOUS"),
                                        new TelemetryClientVm("flt-retleg-2", "drn-ret-2", 10.7700, 106.7200,
                                                        100.0, 15.0, 270.0, 0.0, "AUTONOMOUS")));
                        when(interopClient.getAdsbAircraft()).thenReturn(List.of());
                        when(interopClient.getMetarReports()).thenReturn(List.of());
                        when(interopClient.getActiveAirspaceZones()).thenReturn(List.of());

                        java.util.List<Integer> checkedPathLengths = new java.util.ArrayList<>();
                        when(interopClient.checkAirspacePath(anyList())).thenAnswer(inv -> {
                                List<?> pts = inv.getArgument(0);
                                checkedPathLengths.add(pts.size());
                                return Optional.of(new AirspaceCheckPathClientVm(true, List.of()));
                        });

                        ForesightTimelineVm timeline = service.predict(180, 10, List.of());
                        assertThat(timeline.predictedConflicts()).hasSize(1);
                        service.advise(timeline.predictedConflicts().getFirst());

                        assertThat(checkedPathLengths).isNotEmpty();
                        assertThat(checkedPathLengths).allSatisfy(len -> assertThat(len).isGreaterThanOrEqualTo(3));
                } finally {
                        service.shutdown();
                }
        }

}
