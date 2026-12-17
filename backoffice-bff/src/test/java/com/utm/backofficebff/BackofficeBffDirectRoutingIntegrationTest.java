package com.utm.backofficebff;

import com.utm.backofficebff.BffTestSupport.CapturedRequest;
import com.utm.backofficebff.BffTestSupport.MockUpstreamServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.session.InMemoryWebSessionStore;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.session.store-type=none",
                "management.health.redis.enabled=false",
                "spring.security.oauth2.client.registration.backoffice-bff.client-secret=test-secret"
        })
@Import(BffTestSupport.InMemorySessionTestConfig.class)
@DisplayName("Integration Tests: Backoffice-BFF Direct 6-Service Routing & TokenRelay")
class BackofficeBffDirectRoutingIntegrationTest {

    private static MockUpstreamServer registryServer;
    private static MockUpstreamServer telemetryGatewayServer;
    private static MockUpstreamServer flightOpsServer;
    private static MockUpstreamServer safetyServer;
    private static MockUpstreamServer simulationServer;
    private static MockUpstreamServer externalAisAiServer;
    private static MockUpstreamServer nextjsUiServer;

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryWebSessionStore sessionStore;

    @Autowired
    private ReactiveClientRegistrationRepository clientRegistrationRepository;

    @Autowired
    private ServerOAuth2AuthorizedClientRepository authorizedClientRepository;

    private WebTestClient webTestClient;
    private String sessionId;

    @BeforeAll
    static void startMockUpstreams() {
        registryServer = new MockUpstreamServer("registry-service", false);
        telemetryGatewayServer = new MockUpstreamServer("telemetry-gateway-service", true);
        flightOpsServer = new MockUpstreamServer("flight-ops-service", false);
        safetyServer = new MockUpstreamServer("safety-service", true);
        simulationServer = new MockUpstreamServer("simulation-service", false);
        externalAisAiServer = new MockUpstreamServer("external-ais-ai-service", false);
        nextjsUiServer = new MockUpstreamServer("backoffice-ui", false);
    }

    @AfterAll
    static void stopMockUpstreams() {
        List.of(registryServer, telemetryGatewayServer, flightOpsServer,
                safetyServer, simulationServer, externalAisAiServer, nextjsUiServer)
                .forEach(MockUpstreamServer::close);
    }

    @DynamicPropertySource
    static void registerUpstreamUrls(DynamicPropertyRegistry registry) {
        registry.add("REGISTRY_SERVICE_URL", () -> registryServer.httpUrl());
        registry.add("TELEMETRY_GATEWAY_SERVICE_URL", () -> telemetryGatewayServer.httpUrl());
        registry.add("TELEMETRY_GATEWAY_WS_URL", () -> telemetryGatewayServer.wsUrl());
        registry.add("FLIGHT_OPS_SERVICE_URL", () -> flightOpsServer.httpUrl());
        registry.add("SAFETY_SERVICE_URL", () -> safetyServer.httpUrl());
        registry.add("SAFETY_WS_URL", () -> safetyServer.wsUrl());
        registry.add("SIMULATION_SERVICE_URL", () -> simulationServer.httpUrl());
        registry.add("EXTERNAL_AIS_AI_SERVICE_URL", () -> externalAisAiServer.httpUrl());
        registry.add("BACKOFFICE_UI_URL", () -> nextjsUiServer.httpUrl());
    }

    @BeforeEach
    void setUp() {
        List.of(registryServer, telemetryGatewayServer, flightOpsServer,
                safetyServer, simulationServer, externalAisAiServer, nextjsUiServer)
                .forEach(MockUpstreamServer::clear);
        webTestClient = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(10))
                .build();
        sessionId = BffTestSupport.createAuthenticatedSession(
                sessionStore, clientRegistrationRepository, authorizedClientRepository);
    }

    @Test
    @DisplayName("Should route canonical /api/v1/drones directly to registry-service with TokenRelay Bearer JWT and stripped Cookie")
    void routeRegistry_canonicalPath_forwardsDirectWithBearerTokenAndStripsSessionCookie() {
        webTestClient.get()
                .uri("/api/v1/drones?limit=10&offset=0")
                .cookie("SESSION", sessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("registry-service")
                .jsonPath("$.path").isEqualTo("/api/v1/drones?limit=10&offset=0");

        CapturedRequest captured = registryServer.lastRequest();
        assertThat(captured).isNotNull();
        assertThat(captured.uri()).isEqualTo("/api/v1/drones?limit=10&offset=0");
        assertThat(captured.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN);
        assertThat(captured.cookie()).isNull();
    }

    @Test
    @DisplayName("Should route canonical /api/v1/organizations directly to registry-service with TokenRelay Bearer JWT")
    void routeRegistry_organizationsCanonicalPath_forwardsDirectWithBearerToken() {
        webTestClient.get()
                .uri("/api/v1/organizations/org-42")
                .cookie("SESSION", sessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("registry-service")
                .jsonPath("$.path").isEqualTo("/api/v1/organizations/org-42");

        CapturedRequest captured = registryServer.lastRequest();
        assertThat(captured).isNotNull();
        assertThat(captured.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN);
    }

    @Test
    @DisplayName("Should route hubs, commands, and airspace domains directly to registry-service")
    void routeRegistry_allDomainPrefixes_reachRegistryService() {
        for (String path : List.of("/api/v1/hubs", "/api/v1/commands/flight/f-1", "/api/v1/airspace/zones")) {
            webTestClient.get()
                    .uri(path)
                    .cookie("SESSION", sessionId)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.service").isEqualTo("registry-service");
        }

        assertThat(registryServer.requests())
                .extracting(CapturedRequest::uri)
                .containsExactly("/api/v1/hubs", "/api/v1/commands/flight/f-1", "/api/v1/airspace/zones");
    }

    @Test
    @DisplayName("Should route telemetry, connectivity, and integration domains directly to telemetry-gateway-service")
    void routeTelemetryGateway_canonicalPaths_reachTelemetryGateway() {
        for (String path : List.of(
                "/api/v1/telemetry/active",
                "/api/v1/connectivity/devices",
                "/api/v1/integration/status")) {
            webTestClient.get()
                    .uri(path)
                    .cookie("SESSION", sessionId)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.service").isEqualTo("telemetry-gateway-service");
        }

        assertThat(telemetryGatewayServer.requests())
                .extracting(CapturedRequest::uri)
                .containsExactly(
                        "/api/v1/telemetry/active",
                        "/api/v1/connectivity/devices",
                        "/api/v1/integration/status");
        assertThat(telemetryGatewayServer.requests())
                .allSatisfy(req -> assertThat(req.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN));
    }

    @Test
    @DisplayName("Should route flights, feasibility, missions, executions, templates, and fleet directly to flight-ops-service")
    void routeFlightOps_allDomainPrefixes_reachFlightOpsService() {
        for (String path : List.of(
                "/api/v1/flights",
                "/api/v1/feasibility/check",
                "/api/v1/missions",
                "/api/v1/executions/ex-9/pause",
                "/api/v1/templates",
                "/api/v1/fleet/overview")) {
            webTestClient.get()
                    .uri(path)
                    .cookie("SESSION", sessionId)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.service").isEqualTo("flight-ops-service");
        }

        assertThat(flightOpsServer.requests())
                .extracting(CapturedRequest::uri)
                .containsExactly(
                        "/api/v1/flights",
                        "/api/v1/feasibility/check",
                        "/api/v1/missions",
                        "/api/v1/executions/ex-9/pause",
                        "/api/v1/templates",
                        "/api/v1/fleet/overview");
        assertThat(flightOpsServer.requests())
                .allSatisfy(req -> assertThat(req.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN));
    }

    @Test
    @DisplayName("Should route canonical /api/v1/foresight/demo/start to simulation-service before safety-service")
    void routeSimulationDemo_canonicalPath_takesPrecedenceOverSafetyForesight() {
        webTestClient.post()
                .uri("/api/v1/foresight/demo/start")
                .cookie("SESSION", sessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("simulation-service")
                .jsonPath("$.path").isEqualTo("/api/v1/foresight/demo/start");

        assertThat(simulationServer.requests()).hasSize(1);
        assertThat(simulationServer.lastRequest().authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN);
        assertThat(safetyServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("Should route canonical /api/v1/foresight/demo/reset to simulation-service before safety-service")
    void routeSimulationDemo_resetPath_takesPrecedenceOverSafetyForesight() {
        webTestClient.post()
                .uri("/api/v1/foresight/demo/reset")
                .cookie("SESSION", sessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("simulation-service")
                .jsonPath("$.path").isEqualTo("/api/v1/foresight/demo/reset");

        assertThat(simulationServer.requests()).hasSize(1);
        assertThat(safetyServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("Should route non-demo foresight endpoints to safety-service")
    void routeSafety_foresightNonDemoPaths_routeToSafetyService() {
        for (String path : List.of(
                "/api/v1/foresight/predict?horizon=300",
                "/api/v1/foresight/benchmark/runs")) {
            webTestClient.get()
                    .uri(path)
                    .cookie("SESSION", sessionId)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.service").isEqualTo("safety-service");
        }

        assertThat(safetyServer.requests())
                .extracting(CapturedRequest::uri)
                .containsExactly("/api/v1/foresight/predict?horizon=300", "/api/v1/foresight/benchmark/runs");
        assertThat(simulationServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("Should route conflicts, alerts, and emergency domains directly to safety-service")
    void routeSafety_conflictsAlertsEmergency_routeToSafetyService() {
        for (String path : List.of(
                "/api/v1/conflicts/active",
                "/api/v1/alerts/active",
                "/api/v1/emergency/incidents/active")) {
            webTestClient.get()
                    .uri(path)
                    .cookie("SESSION", sessionId)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.service").isEqualTo("safety-service");
        }

        assertThat(safetyServer.requests())
                .extracting(CapturedRequest::uri)
                .containsExactly(
                        "/api/v1/conflicts/active",
                        "/api/v1/alerts/active",
                        "/api/v1/emergency/incidents/active");
    }

    @Test
    @DisplayName("Should route simulation sessions and device simulation endpoints directly to simulation-service")
    void routeSimulation_canonicalPaths_reachSimulationService() {
        for (String path : List.of(
                "/api/v1/simulation/sessions",
                "/api/v1/simulation/devices/dev-7/power-on")) {
            webTestClient.get()
                    .uri(path)
                    .cookie("SESSION", sessionId)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.service").isEqualTo("simulation-service");
        }

        assertThat(simulationServer.requests())
                .extracting(CapturedRequest::uri)
                .containsExactly(
                        "/api/v1/simulation/sessions",
                        "/api/v1/simulation/devices/dev-7/power-on");
    }

    @Test
    @DisplayName("Should route weather, adsb, notam, openaip, dagr, briefing, and copilot directly to external-ais-ai-service")
    void routeExternalAisAi_allDomainPrefixes_reachExternalAisAiService() {
        for (String path : List.of(
                "/api/v1/weather/metar",
                "/api/v1/adsb/aircraft",
                "/api/v1/notam",
                "/api/v1/openaip/zones",
                "/api/v1/dagr/grid",
                "/api/v1/briefing/flight/f-1",
                "/api/v1/copilot/chat")) {
            webTestClient.get()
                    .uri(path)
                    .cookie("SESSION", sessionId)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.service").isEqualTo("external-ais-ai-service");
        }

        assertThat(externalAisAiServer.requests())
                .extracting(CapturedRequest::uri)
                .containsExactly(
                        "/api/v1/weather/metar",
                        "/api/v1/adsb/aircraft",
                        "/api/v1/notam",
                        "/api/v1/openaip/zones",
                        "/api/v1/dagr/grid",
                        "/api/v1/briefing/flight/f-1",
                        "/api/v1/copilot/chat");
        assertThat(externalAisAiServer.requests())
                .allSatisfy(req -> assertThat(req.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN));
    }

    @Test
    @DisplayName("Should not route retired double-prefix /api/api/v1/** paths to backend services")
    void retiredDoublePrefix_doesNotMatchBackendRoutes() {
        webTestClient.get()
                .uri("/api/api/v1/drones")
                .cookie("SESSION", sessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("backoffice-ui");

        assertThat(registryServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("Should permit unauthenticated Next.js static and Cesium asset requests without redirect")
    void routeNextjsStatic_unauthenticated_permitsStaticAssetsWithoutRedirect() {
        for (String path : List.of("/_next/static/chunks/main.js", "/cesium/Cesium.js", "/favicon.ico", "/icon.svg")) {
            webTestClient.get()
                    .uri(path)
                    .exchange()
                    .expectStatus().isOk()
                    .expectBody()
                    .jsonPath("$.service").isEqualTo("backoffice-ui")
                    .jsonPath("$.path").isEqualTo(path);
        }
    }

    @Test
    @DisplayName("Should proxy authenticated UI page navigations to nextjs-ui fallback")
    void routeNextjsUi_authenticatedPageRequest_proxiesToBackofficeUi() {
        webTestClient.get()
                .uri("/dashboard/control-center")
                .cookie("SESSION", sessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.service").isEqualTo("backoffice-ui")
                .jsonPath("$.path").isEqualTo("/dashboard/control-center");
    }

    @Test
    @DisplayName("Should serve /authentication/user directly from local BFF controller without leaking tokens")
    void localAuthenticationUser_authenticatedSession_servedByBffNotNextjs() {
        webTestClient.get()
                .uri("/authentication/user")
                .cookie("SESSION", sessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.username").isEqualTo("admin")
                .jsonPath("$.email").isEqualTo("admin@utm.local")
                .jsonPath("$.fullName").isEqualTo("UTM Admin")
                .jsonPath("$.orgId").isEqualTo("org-central-01")
                .jsonPath("$.roles[0]").isEqualTo("admin")
                .jsonPath("$.accessToken").doesNotExist()
                .jsonPath("$.token").doesNotExist();

        assertThat(nextjsUiServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("Should permit unauthenticated public /guide and static image routes without OAuth2 redirect")
    void routePublicGuideAndImages_unauthenticated_proxiesWithoutRedirect() {
        for (String path : List.of("/guide", "/guide/quickstart", "/images/utm-logo.webp", "/icon.png")) {
            webTestClient.get()
                    .uri(path)
                    .header("Accept", "text/html,application/xhtml+xml")
                    .exchange()
                    .expectStatus().isOk()
                    .expectHeader().doesNotExist("Location")
                    .expectBody()
                    .jsonPath("$.service").isEqualTo("backoffice-ui")
                    .jsonPath("$.path").isEqualTo(path);
        }
    }

    @Test
    @DisplayName("Should serve authenticated /authentication/session from local BFF controller with canonical roles and capabilities")
    void localAuthenticationSession_authenticatedSession_returnsRolesAndCapabilities() {
        webTestClient.get()
                .uri("/authentication/session")
                .cookie("SESSION", sessionId)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.authenticated").isEqualTo(true)
                .jsonPath("$.user.username").isEqualTo("admin")
                .jsonPath("$.roles[0]").isEqualTo("admin")
                .jsonPath("$.capabilities.canManageOrganizations").isEqualTo(true)
                .jsonPath("$.accessToken").doesNotExist();

        assertThat(nextjsUiServer.requests()).isEmpty();
    }
}
