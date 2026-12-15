package com.utm.externalais.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.externalais.ExternalAisAiTestAssembler;
import com.utm.externalais.ai.api.viewmodel.briefing.AiAssessmentDecisionVm;
import com.utm.externalais.ai.api.viewmodel.briefing.FlightAssessmentVm;
import com.utm.externalais.ai.api.viewmodel.briefing.FlightBriefingVm;
import com.utm.externalais.ai.api.viewmodel.client.AdsbResponseClientVm;
import com.utm.externalais.ai.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.externalais.ai.api.viewmodel.client.EmergencyPageClientVm;
import com.utm.externalais.ai.api.viewmodel.client.FlightClientVm;
import com.utm.externalais.ai.api.viewmodel.client.HubClientVm;
import com.utm.externalais.ai.api.viewmodel.client.NotamResponseClientVm;
import com.utm.externalais.ai.api.viewmodel.client.WeatherGoNoGoClientVm;
import com.utm.externalais.ai.api.viewmodel.copilot.ChatMessageVm;
import com.utm.externalais.ai.api.viewmodel.copilot.CopilotChatPostVm;
import com.utm.externalais.ai.api.viewmodel.copilot.CopilotChatResponseVm;
import com.utm.externalais.ai.application.BriefingService;
import com.utm.externalais.ai.application.CopilotService;
import com.utm.externalais.ai.application.port.AiInteropClientService;
import com.utm.externalais.ai.infrastructure.config.AiServiceUrlConfig;
import com.utm.externalais.weather.api.WeatherAisFeedPort;
import com.utm.externalais.weather.api.viewmodel.adsb.AdsbFeedVm;
import com.utm.externalais.weather.api.viewmodel.notam.NotamFeedVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherGoNoGoVm;
import com.utm.externalais.weather.application.AdsbService;
import com.utm.externalais.weather.application.NotamService;
import com.utm.externalais.weather.application.WeatherAisFeedPortAdapter;
import com.utm.externalais.weather.application.WeatherService;
import com.utm.starter.ai.LlmReasoningClient;
import com.utm.starter.config.CommonJacksonConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.client.RestClient;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: External AIS & AI Services (Briefing, Copilot & In-Process Weather Port)")
class AiServicesTest {

    @Mock
    private AiInteropClientService interopClient;

    private BriefingService briefingService;
    private CopilotService copilotService;

    @BeforeEach
    void setUp() {
        LlmReasoningClient disabledLlmClient = new LlmReasoningClient(
                "", "https://api.anthropic.com", "claude-haiku-4-5-20251001", 5000);
        briefingService = ExternalAisAiTestAssembler.briefingService(interopClient, disabledLlmClient);
        copilotService = ExternalAisAiTestAssembler.copilotService(interopClient, briefingService, disabledLlmClient);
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
    @DisplayName("Client ViewModels - deserializes ADS-B, NOTAM, and emergency page aliases cleanly")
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

    @Test
    @DisplayName("In-process weather port replaces weather-ais HTTP hops with zero RestClient invocations")
    void aiInterop_weatherAdsbNotamCalls_routeInProcessWithZeroHttp() {
        RestClient restClient = mock(RestClient.class);
        WeatherService weatherService = mock(WeatherService.class);
        AdsbService adsbService = mock(AdsbService.class);
        NotamService notamService = mock(NotamService.class);

        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        when(weatherService.getGoNoGo("hub-1")).thenReturn(new WeatherGoNoGoVm(
                "hub-1", "Saigon Central", "GO", 4.5, 6.2, 180, 10000.0, "VFR", "VVTS", 2.0,
                "METAR", 0, List.of(), null, null, now));
        when(adsbService.getAircraft()).thenReturn(new AdsbFeedVm(
                1, now, "adsb.lol", "adsb",
                List.of(new AdsbFeedVm.AdsbAircraftVm(
                        "888123", "HVN214", "VN-A1", "A321", 10.77, 106.70, 3000.0, 914.4,
                        180.0, 92.6, 0.0, 0.0, 250.0, "2000", false, 1.0))));
        when(notamService.getNotams(null)).thenReturn(new NotamFeedVm(
                1, true, List.of("VVTS"), now, "autorouter.aero",
                List.of(new NotamFeedVm.NotamItemVm(
                        "N1", "A01/26", "VVTS", "QRTCA", "Restricted area", "critical",
                        10.82, 106.65, 2.0, 3704.0, 0.0, 1200.0, now, null, "VIP TFR"))));

        WeatherAisFeedPort port = new WeatherAisFeedPortAdapter(weatherService, adsbService, notamService);
        var impl = ExternalAisAiTestAssembler.interopClient(restClient, new AiServiceUrlConfig(), port);

        Optional<WeatherGoNoGoClientVm> wx = impl.getWeatherGoNoGo("hub-1");
        assertThat(wx).isPresent();
        assertThat(wx.get().verdict()).isEqualTo("GO");
        assertThat(wx.get().nearestStation()).isEqualTo("VVTS");

        var aircraft = impl.getAdsbAircraft();
        assertThat(aircraft).hasSize(1);
        assertThat(aircraft.get(0).callsign()).isEqualTo("HVN214");
        assertThat(aircraft.get(0).trackDeg()).isEqualTo(250.0);

        var notams = impl.getNotams();
        assertThat(notams).hasSize(1);
        assertThat(notams.get(0).significance()).isEqualTo("critical");
        assertThat(notams.get(0).permanent()).isTrue();

        verifyNoInteractions(restClient);
    }
}
