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
import com.utm.intelligence.demo.application.ForesightDemoLauncherUseCase;
import com.utm.intelligence.infrastructure.config.ServiceUrlConfig;
import com.utm.intelligence.shared.model.AdsbResponseClientVm;
import com.utm.intelligence.shared.model.AirspaceCheckPathClientVm;
import com.utm.intelligence.shared.model.ConflictClientVm;
import com.utm.intelligence.shared.model.DemoFlightLaunchSpec;
import com.utm.intelligence.shared.model.EmergencyPageClientVm;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.HubClientVm;
import com.utm.intelligence.shared.model.LaunchedDemoFlightVm;
import com.utm.intelligence.shared.model.NotamResponseClientVm;
import com.utm.intelligence.shared.model.WeatherGoNoGoClientVm;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Intelligence Microservice (Briefing, Copilot & Demo Controls)")
class IntelligenceServicesTest {

    @Mock
    private IntelligenceInteropClientService interopClient;

    private BriefingService briefingService;
    private CopilotService copilotService;
    private ForesightDemoLauncherUseCase demoLauncherUseCase;

    @BeforeEach
    void setUp() {
        LlmReasoningClient disabledLlmClient = new LlmReasoningClient(
                "", "https://api.anthropic.com", "claude-haiku-4-5-20251001", 5000);
        briefingService = IntelligenceTestAssembler.briefingService(interopClient, disabledLlmClient);
        copilotService = IntelligenceTestAssembler.copilotService(interopClient, briefingService, disabledLlmClient);
        demoLauncherUseCase = IntelligenceTestAssembler.demoLauncherUseCase(interopClient);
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
    @DisplayName("ForesightDemoLauncherUseCase - launches X-crossing demo flights, resets safety tactical state, and cleans up on reset")
    void demoLauncher_startsRealFlightsAndResetsTacticalStateInSafetyService() {
        HubClientVm d1 = new HubClientVm("hub-d1", "HUB-SGN-D1", "Saigon Central", "ACTIVE", 10.7769, 106.7009);
        HubClientVm tt = new HubClientVm("hub-tt", "HUB-SGN-TT", "Thu Thiem", "ACTIVE", 10.7850, 106.7350);
        HubClientVm td = new HubClientVm("hub-td", "HUB-SGN-TD", "Thu Duc Hub", "ACTIVE", 10.8490, 106.7710);
        HubClientVm d7 = new HubClientVm("hub-d7", "HUB-SGN-D7", "Phu My Hung", "ACTIVE", 10.7290, 106.7210);
        when(interopClient.getAllHubs()).thenReturn(List.of(d1, tt, td, d7));

        List<DemoFlightLaunchSpec> capturedSpecs = new ArrayList<>();
        doAnswer(inv -> {
            DemoFlightLaunchSpec spec = inv.getArgument(0);
            capturedSpecs.add(spec);
            String fid = spec.flightNumberPrefix().endsWith("1") ? "flt-demo-1" : "flt-demo-2";
            String did = spec.flightNumberPrefix().endsWith("1") ? "drn-demo-1" : "drn-demo-2";
            return Optional.of(new LaunchedDemoFlightVm(
                    fid, spec.flightNumberPrefix() + "-1001", did, spec.departureHubId(), "sim-" + fid));
        }).when(interopClient).createAndLaunchDemoFlight(any(DemoFlightLaunchSpec.class));

        DemoStateVm started = demoLauncherUseCase.startDemo();
        assertThat(started.active()).isTrue();
        assertThat(started.flightIds()).containsExactly("flt-demo-1", "flt-demo-2");
        assertThat(demoLauncherUseCase.isDemoActive()).isTrue();
        assertThat(capturedSpecs).hasSize(2);
        assertThat(capturedSpecs.get(0).arrivalHubId()).isEqualTo("hub-td");
        assertThat(capturedSpecs.get(1).arrivalHubId()).isEqualTo("hub-d7");

        DemoStateVm afterReset = demoLauncherUseCase.resetDemo();
        assertThat(afterReset.active()).isFalse();
        assertThat(demoLauncherUseCase.isDemoActive()).isFalse();
        verify(interopClient, times(2)).resetForesightTacticalState();
        verify(interopClient, atLeastOnce()).cleanupDemoScenario(anyCollection(), anyMap());
    }

    @Test
    @DisplayName("ForesightDemoLauncherUseCase - short-circuits and skips FL-DEMO-FS2 when FL-DEMO-FS1 fails")
    void startDemo_whenFirstFlightFails_doesNotLaunchSecondDemoFlight() {
        when(interopClient.getAllHubs()).thenReturn(List.of(
                new HubClientVm("hub-d1", "HUB-SGN-D1", "D1", "active", 10.7769, 106.7009),
                new HubClientVm("hub-tt", "HUB-SGN-TT", "TT", "active", 10.7800, 106.7250)));
        when(interopClient.createAndLaunchDemoFlight(any())).thenReturn(Optional.empty());

        DemoStateVm state = demoLauncherUseCase.startDemo();

        assertThat(state.active()).isTrue();
        assertThat(state.flightIds()).isEmpty();
        verify(interopClient, times(1)).createAndLaunchDemoFlight(any());
    }

    @Test
    @DisplayName("CopilotService - dispatches read tools and returns confirm-gated propose_authorize_flight without executing")
    void copilotService_proposesAuthorizationWithoutExecuting() {
        FlightClientVm scheduledFlight = new FlightClientVm(
                "flt-auth-1", "FLT-VN-888", "drn-1", "hub-sgn", "hub-tdc",
                "scheduled", 60.0, 90.0, null);
        when(interopClient.getFlights("scheduled", null)).thenReturn(List.of(scheduledFlight));
        when(interopClient.getFlights(null, null)).thenReturn(List.of(scheduledFlight));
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
    @SuppressWarnings("unchecked")
    @DisplayName("IntelligenceInteropClientServiceImpl - routes conflict resolution and foresight reset to safety-service:8092")
    void interopClient_resolveConflictsForFlight_filtersPairwiseAndPartnerAndSetsForesightAppliedBy() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdrSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);
        RestClient.RequestBodyUriSpec postUriSpec = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec postSpec = mock(RestClient.RequestBodySpec.class);
        RestClient.ResponseSpec postResp = mock(RestClient.ResponseSpec.class);

        ServiceUrlConfig urlCfg = new ServiceUrlConfig();

        ConflictClientVm matchConflict = new ConflictClientVm(
                "c-pair-target", "loss_of_separation", "critical", "DETECTED", "flt-1", "flt-2", null);
        ConflictClientVm otherPairConflict = new ConflictClientVm(
                "c-pair-other", "loss_of_separation", "high", "DETECTED", "flt-1", "flt-3", null);
        ConflictClientVm singleFlightConflict = new ConflictClientVm(
                "c-airspace", "airspace_breach", "high", "DETECTED", "flt-1", null, null);

        doReturn(getUriSpec).when(restClient).get();
        doReturn(getHdrSpec).when(getUriSpec).uri(anyString());
        doReturn(getResp).when(getHdrSpec).retrieve();
        when(getResp.body(any(ParameterizedTypeReference.class)))
                .thenReturn(List.of(matchConflict, otherPairConflict, singleFlightConflict));

        doReturn(postUriSpec).when(restClient).post();
        doReturn(postSpec).when(postUriSpec).uri(anyString(), anyString());
        doReturn(postSpec).when(postUriSpec).uri(anyString());
        doReturn(postSpec).when(postSpec).headers(any());
        doReturn(postSpec).when(postSpec).contentType(any());
        doReturn(postSpec).when(postSpec).body(any(Object.class));
        doReturn(postResp).when(postSpec).retrieve();
        doReturn(ResponseEntity.ok().build()).when(postResp).toBodilessEntity();

        var impl = IntelligenceTestAssembler.interopClient(restClient, urlCfg);
        impl.resolveConflictsForFlight("flt-1", "flt-2", "hold", Map.of("durationSeconds", 15));
        impl.resetForesightTacticalState();

        verify(postUriSpec, times(1))
                .uri("http://safety-service:8092/api/v1/conflicts/{id}/resolve", "c-pair-target");
        verify(postUriSpec, never())
                .uri("http://safety-service:8092/api/v1/conflicts/{id}/resolve", "c-pair-other");
        verify(postUriSpec, never())
                .uri("http://safety-service:8092/api/v1/conflicts/{id}/resolve", "c-airspace");
        verify(postUriSpec, times(1))
                .uri("http://safety-service:8092/api/v1/foresight/reset-state");

        ArgumentCaptor<Map<?, ?>> bodyCaptor = ArgumentCaptor.captor();
        verify(postSpec).body(bodyCaptor.capture());
        Map<?, ?> payload = bodyCaptor.getValue();
        assertThat(payload.get("strategy")).isEqualTo("hold");
        assertThat(payload.get("actions")).isInstanceOf(Map.class);
        Map<?, ?> actions = (Map<?, ?>) payload.get("actions");
        assertThat(actions).isNotNull();
        assertThat(actions.get("appliedBy")).isEqualTo("foresight_4d");
        assertThat(actions.get("appliedForesightStrategy")).isEqualTo("hold");
    }

    @Test
    @DisplayName("CopilotService - deterministic weather turn reuses fetched hubs instead of calling getAllHubs twice")
    void copilotService_weatherPrompt_fetchesHubsOnce() {
        HubClientVm hub = new HubClientVm(
                "3fa85f64-5717-4562-b3fc-2c963f66afa6", "HUB-SGN", "Saigon Central", "ACTIVE", 10.77, 106.70);
        WeatherGoNoGoClientVm wx = new WeatherGoNoGoClientVm(
                hub.id(), hub.name(), "GO", 3.0, 5.0, 90, 9999.0, "VFR", "VVTS", List.of());
        when(interopClient.getAllHubs()).thenReturn(List.of(hub));
        when(interopClient.getWeatherGoNoGo(hub.id())).thenReturn(Optional.of(wx));

        CopilotChatResponseVm res = copilotService.chat(new CopilotChatPostVm(List.of(
                new ChatMessageVm("user", "Check weather at HUB-SGN"))));

        assertThat(res.toolTrace()).hasSize(1);
        verify(interopClient, times(1)).getAllHubs();
    }
}
