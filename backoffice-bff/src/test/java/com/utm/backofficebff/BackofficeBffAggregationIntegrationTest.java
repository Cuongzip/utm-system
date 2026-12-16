package com.utm.backofficebff;

import com.utm.backofficebff.BffTestSupport.CapturedRequest;
import com.utm.backofficebff.BffTestSupport.MockUpstreamServer;
import com.utm.backofficebff.infrastructure.BffReactiveCache;
import com.utm.backofficebff.infrastructure.BffUpstreamDegradationTracker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.session.InMemoryWebSessionStore;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.session.store-type=none",
                "management.health.redis.enabled=false",
                "spring.security.oauth2.client.registration.backoffice-bff.client-secret=test-secret",
                "bff.upstream.timeout-ms=3000"
        })
@Import(BffTestSupport.InMemorySessionTestConfig.class)
@DisplayName("Integration Tests: BFF 4 Reactive Aggregation & Capabilities Endpoints")
class BackofficeBffAggregationIntegrationTest {

    record StubResponse(int status, String body) {
        static StubResponse ok(String json) {
            return new StubResponse(200, json);
        }

        static StubResponse status(int code) {
            return new StubResponse(code, "{\"error\":\"status-" + code + "\"}");
        }
    }

    static final class StubUpstreamServer implements AutoCloseable {
        private final String serviceName;
        private final CopyOnWriteArrayList<CapturedRequest> requests = new CopyOnWriteArrayList<>();
        private final Map<String, BiFunction<String, String, StubResponse>> routes = new ConcurrentHashMap<>();
        private final DisposableServer server;

        StubUpstreamServer(String serviceName) {
            this.serviceName = serviceName;
            this.server = HttpServer.create()
                    .host("127.0.0.1")
                    .port(0)
                    .handle((req, res) -> req.receive().aggregate().asString()
                            .defaultIfEmpty("")
                            .flatMap(body -> {
                                String uri = req.uri();
                                requests.add(new CapturedRequest(
                                        serviceName,
                                        req.method().name(),
                                        uri,
                                        req.requestHeaders().get("Authorization"),
                                        req.requestHeaders().get("Cookie"),
                                        null,
                                        false));
                                BiFunction<String, String, StubResponse> handler = routes.get(uri);
                                if (handler == null) {
                                    String pathOnly = uri.contains("?") ? uri.substring(0, uri.indexOf('?')) : uri;
                                    handler = routes.get(pathOnly);
                                }
                                StubResponse stub = handler != null ? handler.apply(uri, body) : StubResponse.status(404);
                                return res.status(stub.status())
                                        .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                                        .sendString(Mono.just(stub.body()))
                                        .then();
                            }))
                    .bindNow();
        }

        void stub(String path, StubResponse response) {
            routes.put(path, (uri, body) -> response);
        }

        void stubWithBody(String path, Function<String, StubResponse> handler) {
            routes.put(path, (uri, body) -> handler.apply(body));
        }

        void reset() {
            requests.clear();
            routes.clear();
        }

        String httpUrl() {
            return "http://127.0.0.1:" + server.port();
        }

        List<CapturedRequest> requests() {
            return List.copyOf(requests);
        }

        @Override
        public void close() {
            server.disposeNow();
        }
    }

    private static StubUpstreamServer registryServer;
    private static StubUpstreamServer telemetryGatewayServer;
    private static StubUpstreamServer flightOpsServer;
    private static StubUpstreamServer safetyServer;
    private static StubUpstreamServer externalAisAiServer;
    private static MockUpstreamServer nextjsUiServer;

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryWebSessionStore sessionStore;

    @Autowired
    private ReactiveClientRegistrationRepository clientRegistrationRepository;

    @Autowired
    private ServerOAuth2AuthorizedClientRepository authorizedClientRepository;

    @Autowired
    private MeterRegistry meterRegistry;

    @Autowired
    private BffReactiveCache bffReactiveCache;

    private WebTestClient webTestClient;
    private String adminSessionId;

    @BeforeAll
    static void startServers() {
        registryServer = new StubUpstreamServer("registry-service");
        telemetryGatewayServer = new StubUpstreamServer("telemetry-gateway-service");
        flightOpsServer = new StubUpstreamServer("flight-ops-service");
        safetyServer = new StubUpstreamServer("safety-service");
        externalAisAiServer = new StubUpstreamServer("external-ais-ai-service");
        nextjsUiServer = new MockUpstreamServer("backoffice-ui", false);
    }

    @AfterAll
    static void stopServers() {
        List.of(registryServer, telemetryGatewayServer, flightOpsServer, safetyServer, externalAisAiServer)
                .forEach(StubUpstreamServer::close);
        nextjsUiServer.close();
    }

    @DynamicPropertySource
    static void registerUrls(DynamicPropertyRegistry registry) {
        registry.add("REGISTRY_SERVICE_URL", () -> registryServer.httpUrl());
        registry.add("TELEMETRY_GATEWAY_SERVICE_URL", () -> telemetryGatewayServer.httpUrl());
        registry.add("FLIGHT_OPS_SERVICE_URL", () -> flightOpsServer.httpUrl());
        registry.add("SAFETY_SERVICE_URL", () -> safetyServer.httpUrl());
        registry.add("EXTERNAL_AIS_AI_SERVICE_URL", () -> externalAisAiServer.httpUrl());
        registry.add("BACKOFFICE_UI_URL", () -> nextjsUiServer.httpUrl());
    }

    @BeforeEach
    void setUp() {
        List.of(registryServer, telemetryGatewayServer, flightOpsServer, safetyServer, externalAisAiServer)
                .forEach(StubUpstreamServer::reset);
        nextjsUiServer.clear();
        bffReactiveCache.clear();
        webTestClient = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(10))
                .build();
        adminSessionId = BffTestSupport.createAuthenticatedSession(
                sessionStore, clientRegistrationRepository, authorizedClientRepository,
                "admin", List.of("admin"));
    }

    private double degradedCount(String upstream) {
        Counter counter = meterRegistry.find(BffUpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", upstream)
                .counter();
        return counter != null ? counter.count() : 0.0;
    }

    @Test
    @DisplayName("GET /api/v1/bff/alerts/live-feed aggregates targeted entities without limit=0 scans")
    void liveAlertsFeed_withReferencedEntities_resolvesTargetedIdsWithoutFullTableScans() {
        safetyServer.stub("/api/v1/alerts/active", StubResponse.ok("""
                [{"id":"alert-1","alertType":"GEOFENCE_BREACH","severity":"CRITICAL","status":"ACTIVE",
                  "flightId":"flight-1","droneId":"drone-1","hubId":"hub-1","message":"Zone breach"}]
                """));
        safetyServer.stub("/api/v1/emergency/incidents/active", StubResponse.ok("""
                [{"id":"inc-1","flightId":"flight-1","droneId":"drone-2","emergencyType":"battery_low",
                  "severity":"critical","status":"active"}]
                """));
        safetyServer.stub("/api/v1/emergency/incidents/pending", StubResponse.ok("""
                [{"incidentId":"inc-1","incident":{"id":"inc-1","flightId":"flight-1","droneId":"drone-2"},
                  "timeoutAt":"2026-12-16T06:00:00Z"}]
                """));
        flightOpsServer.stub("/api/v1/flights/batch", StubResponse.ok("""
                {"items":[{"id":"flight-1","flightNumber":"FLT-2026-001","status":"active"}],"total":1}
                """));
        registryServer.stub("/api/v1/drones/batch", StubResponse.ok("""
                {"items":[
                  {"id":"drone-1","registrationNumber":"VN-UAV-001","model":"Matrice 350","status":"in_flight"},
                  {"id":"drone-2","registrationNumber":"VN-UAV-002","model":"Matrice 30","status":"in_flight"}
                ],"total":2}
                """));
        registryServer.stub("/api/v1/hubs/batch", StubResponse.ok("""
                {"items":[{"id":"hub-1","code":"HUB-SGN-01","name":"Saigon Central Hub","status":"active"}],"total":1}
                """));

        webTestClient.get()
                .uri("/api/v1/bff/alerts/live-feed")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.alerts.length()").isEqualTo(1)
                .jsonPath("$.activeIncidents.length()").isEqualTo(1)
                .jsonPath("$.pendingIncidents.length()").isEqualTo(1)
                .jsonPath("$.flights['flight-1'].code").isEqualTo("FLT-2026-001")
                .jsonPath("$.flights['flight-1'].status").isEqualTo("active")
                .jsonPath("$.drones['drone-1'].code").isEqualTo("VN-UAV-001")
                .jsonPath("$.drones['drone-2'].code").isEqualTo("VN-UAV-002")
                .jsonPath("$.hubs['hub-1'].code").isEqualTo("HUB-SGN-01")
                .jsonPath("$.degradedSources").isEmpty()
                .jsonPath("$.asOf").isNotEmpty();

        assertThat(flightOpsServer.requests())
                .hasSize(1)
                .allSatisfy(req -> {
                    assertThat(req.method()).isEqualTo("POST");
                    assertThat(req.uri()).isEqualTo("/api/v1/flights/batch");
                    assertThat(req.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN);
                    assertThat(req.cookie()).isNull();
                });
        assertThat(registryServer.requests())
                .extracting(CapturedRequest::uri)
                .containsExactlyInAnyOrder("/api/v1/drones/batch", "/api/v1/hubs/batch")
                .noneMatch(uri -> uri.contains("limit=0"));
        assertThat(nextjsUiServer.requests()).isEmpty();

        webTestClient.get()
                .uri("/api/v1/bff/alerts/live-feed")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.flights['flight-1'].code").isEqualTo("FLT-2026-001")
                .jsonPath("$.drones['drone-2'].code").isEqualTo("VN-UAV-002");
        assertThat(flightOpsServer.requests()).hasSize(1);
        assertThat(registryServer.requests()).hasSize(2);
    }

    @Test
    @DisplayName("GET /api/v1/bff/alerts/live-feed skips flight-ops and registry calls completely when feed is empty")
    void liveAlertsFeed_emptySafetyStreams_makesZeroEntityResolutionCalls() {
        safetyServer.stub("/api/v1/alerts/active", StubResponse.ok("[]"));
        safetyServer.stub("/api/v1/emergency/incidents/active", StubResponse.ok("[]"));
        safetyServer.stub("/api/v1/emergency/incidents/pending", StubResponse.ok("[]"));

        webTestClient.get()
                .uri("/api/v1/bff/alerts/live-feed")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.alerts").isEmpty()
                .jsonPath("$.activeIncidents").isEmpty()
                .jsonPath("$.pendingIncidents").isEmpty()
                .jsonPath("$.flights").isEmpty()
                .jsonPath("$.drones").isEmpty()
                .jsonPath("$.hubs").isEmpty()
                .jsonPath("$.degradedSources").isEmpty();

        assertThat(flightOpsServer.requests()).isEmpty();
        assertThat(registryServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("GET /api/v1/bff/alerts/live-feed records degradedSources and increments utm_upstream_degraded_total on failure")
    void liveAlertsFeed_partialUpstreamFailure_recordsDegradationAndIncrementsMetric() {
        double beforePending = degradedCount("safety-emergency-pending");
        double beforeFlight = degradedCount("flight-ops");

        safetyServer.stub("/api/v1/alerts/active", StubResponse.ok("""
                [{"id":"alert-2","flightId":"flight-err","severity":"HIGH","status":"ACTIVE"}]
                """));
        safetyServer.stub("/api/v1/emergency/incidents/active", StubResponse.ok("[]"));
        safetyServer.stub("/api/v1/emergency/incidents/pending", StubResponse.status(503));
        flightOpsServer.stub("/api/v1/flights/batch", StubResponse.status(500));

        webTestClient.get()
                .uri("/api/v1/bff/alerts/live-feed")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.alerts.length()").isEqualTo(1)
                .jsonPath("$.pendingIncidents").isEmpty()
                .jsonPath("$.degradedSources").value(sources -> {
                    @SuppressWarnings("unchecked")
                    List<String> list = (List<String>) sources;
                    assertThat(list).contains("safety-emergency-pending", "flight-ops");
                });

        assertThat(degradedCount("safety-emergency-pending")).isGreaterThan(beforePending);
        assertThat(degradedCount("flight-ops")).isGreaterThan(beforeFlight);
    }

    @Test
    @DisplayName("GET /api/v1/bff/flights/{id}/replay-dossier aggregates all 6+ streams at canonical path")
    void flightReplayDossier_validFlight_aggregatesAllStreamsAndHubReferences() {
        flightOpsServer.stub("/api/v1/flights/flight-42", StubResponse.ok("""
                {"id":"flight-42","flightNumber":"FLT-042","status":"completed",
                 "droneId":"drone-42","departureHubId":"hub-dep","arrivalHubId":"hub-arr"}
                """));
        flightOpsServer.stub("/api/v1/flights/flight-42/conformance", StubResponse.ok("""
                {"flightId":"flight-42","status":"conformant","conformanceRatePct":99.2}
                """));
        telemetryGatewayServer.stub("/api/v1/telemetry/flight/flight-42", StubResponse.ok("""
                [{"id":"t-1","flightId":"flight-42","latitude":10.77,"longitude":106.70,"altitude":85.0},
                 {"id":"t-2","flightId":"flight-42","latitude":10.78,"longitude":106.71,"altitude":90.0}]
                """));
        registryServer.stub("/api/v1/commands/flight/flight-42", StubResponse.ok("""
                [{"id":"cmd-1","flightId":"flight-42","commandType":"DIVERT",
                  "parameters":"{\\"targetHubId\\":\\"hub-divert\\"}"}]
                """));
        registryServer.stub("/api/v1/airspace/zones?status=active&limit=0", StubResponse.ok("""
                {"items":[{"id":"zone-1","code":"NFZ-01","status":"active"}],"total":1}
                """));
        registryServer.stub("/api/v1/drones/drone-42", StubResponse.ok("""
                {"id":"drone-42","registrationNumber":"VN-UAV-042","model":"Matrice 350"}
                """));
        registryServer.stubWithBody("/api/v1/hubs/batch", reqBody -> {
            if (reqBody.contains("hub-divert")) {
                return StubResponse.ok("{\"items\":[{\"id\":\"hub-divert\",\"code\":\"HUB-ALT\",\"name\":\"Alternate Hub\"}],\"total\":1}");
            }
            return StubResponse.ok("""
                    {"items":[
                      {"id":"hub-dep","code":"HUB-DEP","name":"Departure Hub"},
                      {"id":"hub-arr","code":"HUB-ARR","name":"Arrival Hub"}
                    ],"total":2}
                    """);
        });
        safetyServer.stub("/api/v1/conflicts?flightId=flight-42", StubResponse.ok("""
                [{"id":"cnf-1","primaryFlightId":"flight-42","severity":"high"},
                 {"id":"cnf-other","primaryFlightId":"flight-99","severity":"low"}]
                """));
        safetyServer.stub("/api/v1/emergency/incidents?droneId=drone-42&limit=200", StubResponse.ok("""
                {"data":[
                  {"id":"inc-42","flightId":"flight-42","droneId":"drone-42","emergencyType":"battery_low"},
                  {"id":"inc-other","flightId":"flight-99","droneId":"drone-42","emergencyType":"signal_weak"}
                ],"total":2}
                """));

        webTestClient.get()
                .uri("/api/v1/bff/flights/flight-42/replay-dossier")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.flight.flightNumber").isEqualTo("FLT-042")
                .jsonPath("$.conformance.status").isEqualTo("conformant")
                .jsonPath("$.telemetry.length()").isEqualTo(2)
                .jsonPath("$.commands.length()").isEqualTo(1)
                .jsonPath("$.airspaceZones.length()").isEqualTo(1)
                .jsonPath("$.conflicts.length()").isEqualTo(1)
                .jsonPath("$.conflicts[0].id").isEqualTo("cnf-1")
                .jsonPath("$.incidents.length()").isEqualTo(1)
                .jsonPath("$.incidents[0].id").isEqualTo("inc-42")
                .jsonPath("$.drone.registrationNumber").isEqualTo("VN-UAV-042")
                .jsonPath("$.hubs.length()").isEqualTo(3)
                .jsonPath("$.degradedSources").isEmpty()
                .jsonPath("$.asOf").isNotEmpty();

        assertThat(telemetryGatewayServer.requests())
                .allSatisfy(req -> assertThat(req.authorization())
                        .isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN));
        assertThat(nextjsUiServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("GET /api/v1/bff/flights/{id}/replay-dossier propagates genuine 404 and 403 from flight-ops")
    void flightReplayDossier_primaryFlightNotFoundOrForbidden_propagatesStatus() {
        flightOpsServer.stub("/api/v1/flights/missing-flight", StubResponse.status(404));
        flightOpsServer.stub("/api/v1/flights/restricted-flight", StubResponse.status(403));

        webTestClient.get()
                .uri("/api/v1/bff/flights/missing-flight/replay-dossier")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isNotFound();

        webTestClient.get()
                .uri("/api/v1/bff/flights/restricted-flight/replay-dossier")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isForbidden();

        assertThat(telemetryGatewayServer.requests()).isEmpty();
        assertThat(safetyServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("GET /api/v1/bff/flights/{id}/replay-dossier degrades gracefully when secondary streams fail")
    void flightReplayDossier_secondaryFailure_populatesDegradedSourcesAndIncrementsMetric() {
        double beforeTelemetry = degradedCount("telemetry-gateway");

        flightOpsServer.stub("/api/v1/flights/flight-deg", StubResponse.ok("""
                {"id":"flight-deg","flightNumber":"FLT-DEG","status":"completed"}
                """));
        flightOpsServer.stub("/api/v1/flights/flight-deg/conformance", StubResponse.status(404));
        telemetryGatewayServer.stub("/api/v1/telemetry/flight/flight-deg", StubResponse.status(503));
        registryServer.stub("/api/v1/commands/flight/flight-deg", StubResponse.ok("[]"));
        registryServer.stub("/api/v1/airspace/zones?status=active&limit=0", StubResponse.ok("{\"items\":[]}"));
        safetyServer.stub("/api/v1/conflicts?flightId=flight-deg", StubResponse.ok("[]"));
        safetyServer.stub("/api/v1/emergency/incidents?limit=200", StubResponse.ok("{\"data\":[]}"));

        webTestClient.get()
                .uri("/api/v1/bff/flights/flight-deg/replay-dossier")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.flight.id").isEqualTo("flight-deg")
                .jsonPath("$.conformance").isEmpty()
                .jsonPath("$.telemetry").isEmpty()
                .jsonPath("$.degradedSources").value(sources -> {
                    @SuppressWarnings("unchecked")
                    List<String> list = (List<String>) sources;
                    assertThat(list).containsExactly("telemetry-gateway");
                });

        assertThat(degradedCount("telemetry-gateway")).isGreaterThan(beforeTelemetry);
    }

    @Test
    @DisplayName("GET /api/v1/bff/dashboard/snapshot aggregates multi-service state and handles partial degradation")
    void dashboardSnapshot_parallelAggregationAndPartialDegradation() {
        double beforeWeather = degradedCount("external-ais-ai");

        flightOpsServer.stub("/api/v1/flights?limit=0", StubResponse.ok("""
                {"items":[
                  {"id":"f-1","flightNumber":"FLT-001","status":"active"},
                  {"id":"f-2","flightNumber":"FLT-002","status":"completed"}
                ],"total":2}
                """));
        registryServer.stub("/api/v1/hubs?limit=0", StubResponse.ok("""
                {"items":[
                  {"id":"h-1","code":"HUB-01","status":"active"},
                  {"id":"h-2","code":"HUB-02","status":"maintenance"}
                ],"total":2}
                """));
        registryServer.stub("/api/v1/drones?limit=0", StubResponse.ok("""
                {"items":[{"id":"d-1","registrationNumber":"VN-01"}],"total":1}
                """));
        registryServer.stub("/api/v1/airspace/zones?limit=0", StubResponse.ok("""
                {"items":[{"id":"z-1","code":"NFZ-1","status":"active"}],"total":1}
                """));
        safetyServer.stub("/api/v1/conflicts/active", StubResponse.ok("""
                [{"id":"c-1","severity":"high"}]
                """));
        safetyServer.stub("/api/v1/emergency/incidents/active", StubResponse.ok("[]"));
        safetyServer.stub("/api/v1/alerts/active", StubResponse.ok("""
                [{"id":"a-1","status":"ACTIVE"}]
                """));
        externalAisAiServer.stub("/api/v1/weather/sigmet", StubResponse.status(503));

        webTestClient.get()
                .uri("/api/v1/bff/dashboard/snapshot")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.flights.length()").isEqualTo(2)
                .jsonPath("$.activeFlights.length()").isEqualTo(1)
                .jsonPath("$.hubs.length()").isEqualTo(2)
                .jsonPath("$.drones.length()").isEqualTo(1)
                .jsonPath("$.airspaceZones.length()").isEqualTo(1)
                .jsonPath("$.activeConflicts.length()").isEqualTo(1)
                .jsonPath("$.activeAlerts.length()").isEqualTo(1)
                .jsonPath("$.weatherAlerts").isEmpty()
                .jsonPath("$.summary.totalFlights").isEqualTo(2)
                .jsonPath("$.summary.activeFlights").isEqualTo(1)
                .jsonPath("$.summary.onlineHubs").isEqualTo(1)
                .jsonPath("$.summary.totalDrones").isEqualTo(1)
                .jsonPath("$.degradedSources[0]").isEqualTo("external-ais-ai")
                .jsonPath("$.asOf").isNotEmpty();

        assertThat(degradedCount("external-ais-ai")).isGreaterThan(beforeWeather);
        assertThat(nextjsUiServer.requests()).isEmpty();

        int flightCallsBeforeWarm = flightOpsServer.requests().size();
        int registryCallsBeforeWarm = registryServer.requests().size();
        int weatherCallsBeforeWarm = externalAisAiServer.requests().size();
        webTestClient.get()
                .uri("/api/v1/bff/dashboard/snapshot")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.hubs.length()").isEqualTo(2)
                .jsonPath("$.degradedSources[0]").isEqualTo("external-ais-ai");
        assertThat(flightOpsServer.requests()).hasSize(flightCallsBeforeWarm);
        assertThat(registryServer.requests()).hasSize(registryCallsBeforeWarm);
        assertThat(externalAisAiServer.requests()).hasSize(weatherCallsBeforeWarm + 1);
    }

    @Test
    @DisplayName("GET /api/v1/bff/auth/capabilities returns exact 4-role matrix and strips non-UTM realm roles")
    void authCapabilities_allFourCanonicalRoles_returnAuthoritativeCapabilities() {
        String atcSession = BffTestSupport.createAuthenticatedSession(
                sessionStore, clientRegistrationRepository, authorizedClientRepository,
                "atc_hanoi", List.of("atc", "offline_access", "uma_authorization", "default-roles-utm"));
        String hubOpSession = BffTestSupport.createAuthenticatedSession(
                sessionStore, clientRegistrationRepository, authorizedClientRepository,
                "operator", List.of("hub_operator", "offline_access", "operator"));
        String pilotSession = BffTestSupport.createAuthenticatedSession(
                sessionStore, clientRegistrationRepository, authorizedClientRepository,
                "pilot_nam", List.of("pilot", "viewer"));

        webTestClient.get()
                .uri("/api/v1/bff/auth/capabilities")
                .cookie("SESSION", adminSessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.user.username").isEqualTo("admin")
                .jsonPath("$.roles").isEqualTo(List.of("admin"))
                .jsonPath("$.capabilities.canCreateAirspaceZone").isEqualTo(true)
                .jsonPath("$.capabilities.canDeleteAirspaceZone").isEqualTo(true)
                .jsonPath("$.capabilities.canManageOrganizations").isEqualTo(true)
                .jsonPath("$.capabilities.canManageApiKeys").isEqualTo(true);

        webTestClient.get()
                .uri("/api/v1/bff/auth/capabilities")
                .cookie("SESSION", atcSession)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.user.username").isEqualTo("atc_hanoi")
                .jsonPath("$.roles").isEqualTo(List.of("atc"))
                .jsonPath("$.capabilities.canCreateAirspaceZone").isEqualTo(true)
                .jsonPath("$.capabilities.canEditAirspaceZone").isEqualTo(true)
                .jsonPath("$.capabilities.canDeleteAirspaceZone").isEqualTo(false)
                .jsonPath("$.capabilities.canAuthorizeFlight").isEqualTo(true)
                .jsonPath("$.capabilities.canManageFleet").isEqualTo(false);

        webTestClient.get()
                .uri("/api/v1/bff/auth/capabilities")
                .cookie("SESSION", hubOpSession)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.roles").isEqualTo(List.of("hub_operator"))
                .jsonPath("$.capabilities.canCreateAirspaceZone").isEqualTo(false)
                .jsonPath("$.capabilities.canEditAirspaceZone").isEqualTo(false)
                .jsonPath("$.capabilities.canDeleteAirspaceZone").isEqualTo(false)
                .jsonPath("$.capabilities.canEditHub").isEqualTo(true)
                .jsonPath("$.capabilities.canManageFleet").isEqualTo(true)
                .jsonPath("$.capabilities.canResolveConflict").isEqualTo(true);

        webTestClient.get()
                .uri("/api/v1/bff/auth/capabilities")
                .cookie("SESSION", pilotSession)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.roles").isEqualTo(List.of("pilot"))
                .jsonPath("$.capabilities.canCreateAirspaceZone").isEqualTo(false)
                .jsonPath("$.capabilities.canDeleteAirspaceZone").isEqualTo(false)
                .jsonPath("$.capabilities.canCreateFlight").isEqualTo(true)
                .jsonPath("$.capabilities.canCreateDrone").isEqualTo(true)
                .jsonPath("$.capabilities.canDeleteDrone").isEqualTo(false)
                .jsonPath("$.capabilities.canAuthorizeFlight").isEqualTo(false);

        assertThat(nextjsUiServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("All 4 BFF aggregation endpoints return 401 Unauthorized when unauthenticated")
    void allFourBffEndpoints_unauthenticated_return401() {
        for (String path : List.of(
                "/api/v1/bff/alerts/live-feed",
                "/api/v1/bff/flights/flight-1/replay-dossier",
                "/api/v1/bff/dashboard/snapshot",
                "/api/v1/bff/auth/capabilities")) {
            webTestClient.get()
                    .uri(path)
                    .exchange()
                    .expectStatus().isUnauthorized();
        }
    }
}
