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
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketMessage;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.reactive.socket.client.ReactorNettyWebSocketClient;
import org.springframework.web.server.session.InMemoryWebSessionStore;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.session.store-type=none",
                "management.health.redis.enabled=false",
                "spring.security.oauth2.client.registration.backoffice-bff.client-secret=test-secret"
        })
@Import(BffTestSupport.InMemorySessionTestConfig.class)
@DisplayName("Integration Tests: Backoffice-BFF Authenticated STOMP WebSocket Proxy")
class BackofficeBffWebSocketAuthIntegrationTest {

    private static MockUpstreamServer telemetryWsServer;
    private static MockUpstreamServer safetyWsServer;

    @LocalServerPort
    private int port;

    @Autowired
    private InMemoryWebSessionStore sessionStore;

    @Autowired
    private ReactiveClientRegistrationRepository clientRegistrationRepository;

    @Autowired
    private ServerOAuth2AuthorizedClientRepository authorizedClientRepository;

    private WebTestClient webTestClient;
    private ReactorNettyWebSocketClient webSocketClient;
    private String sessionId;

    @BeforeAll
    static void startMockWsUpstreams() {
        telemetryWsServer = new MockUpstreamServer("telemetry-gateway-service", true);
        safetyWsServer = new MockUpstreamServer("safety-service", true);
    }

    @AfterAll
    static void stopMockWsUpstreams() {
        telemetryWsServer.close();
        safetyWsServer.close();
    }

    @DynamicPropertySource
    static void registerWsUpstreamUrls(DynamicPropertyRegistry registry) {
        registry.add("TELEMETRY_GATEWAY_SERVICE_URL", () -> telemetryWsServer.httpUrl());
        registry.add("TELEMETRY_GATEWAY_WS_URL", () -> telemetryWsServer.wsUrl());
        registry.add("SAFETY_SERVICE_URL", () -> safetyWsServer.httpUrl());
        registry.add("SAFETY_WS_URL", () -> safetyWsServer.wsUrl());
    }

    @BeforeEach
    void setUp() {
        telemetryWsServer.clear();
        safetyWsServer.clear();
        webTestClient = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(10))
                .build();
        webSocketClient = new ReactorNettyWebSocketClient();
        sessionId = BffTestSupport.createAuthenticatedSession(
                sessionStore, clientRegistrationRepository, authorizedClientRepository);
    }

    @Test
    @DisplayName("Should reject unauthenticated /ws/telemetry HTTP upgrade with 401 Unauthorized and no redirect")
    void wsTelemetry_unauthenticatedUpgrade_returns401UnauthorizedNot302() {
        webTestClient.get()
                .uri("/ws/telemetry")
                .header("Upgrade", "websocket")
                .header("Connection", "Upgrade")
                .header("Sec-WebSocket-Version", "13")
                .header("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ==")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().doesNotExist(HttpHeaders.LOCATION);

        assertThatThrownBy(() -> webSocketClient
                .execute(URI.create("ws://127.0.0.1:" + port + "/ws/telemetry"), session -> Mono.empty())
                .block(Duration.ofSeconds(5)))
                .hasMessageContaining("401");

        assertThat(telemetryWsServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("Should reject unauthenticated /ws/safety, /ws/alert, and /ws/emergency with 401 Unauthorized")
    void wsSafetyAndAliases_unauthenticatedUpgrade_returns401Unauthorized() {
        for (String wsPath : List.of("/ws/safety", "/ws/alert", "/ws/emergency")) {
            webTestClient.get()
                    .uri(wsPath)
                    .header("Accept", "text/html, */*")
                    .header("Upgrade", "websocket")
                    .header("Connection", "Upgrade")
                    .exchange()
                    .expectStatus().isUnauthorized()
                    .expectHeader().doesNotExist(HttpHeaders.LOCATION);
        }

        assertThat(safetyWsServer.requests()).isEmpty();
    }

    @Test
    @DisplayName("Should upgrade authenticated /ws/telemetry to 101, inject Bearer JWT via TokenRelay, and relay STOMP frames")
    void wsTelemetry_authenticatedSession_upgrades101RelaysBearerJwtAndExchangesStompFrames() {
        List<String> received = executeAuthenticatedStompExchange("/ws/telemetry", "/topic/telemetry/live");

        assertThat(received).hasSize(2);
        assertThat(received.get(0)).contains("CONNECTED").contains("server:telemetry-gateway-service");
        assertThat(received.get(1)).contains("MESSAGE").contains("path:/ws").contains("SUBSCRIBE");

        CapturedRequest upstream = telemetryWsServer.lastRequest();
        assertThat(upstream).isNotNull();
        assertThat(upstream.websocketUpgrade()).isTrue();
        assertThat(upstream.uri()).isEqualTo("/ws");
        assertThat(upstream.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN);
        assertThat(upstream.cookie()).isNull();
        assertThat(upstream.subProtocol()).contains("v12.stomp");
    }

    @Test
    @DisplayName("Should upgrade authenticated /ws/safety to 101, inject Bearer JWT via TokenRelay, and relay STOMP frames")
    void wsSafety_authenticatedSession_upgrades101RelaysBearerJwtAndExchangesStompFrames() {
        List<String> received = executeAuthenticatedStompExchange("/ws/safety", "/topic/alerts/live");

        assertThat(received).hasSize(2);
        assertThat(received.get(0)).contains("CONNECTED").contains("server:safety-service");
        assertThat(received.get(1)).contains("MESSAGE").contains("path:/ws").contains("/topic/alerts/live");

        CapturedRequest upstream = safetyWsServer.lastRequest();
        assertThat(upstream).isNotNull();
        assertThat(upstream.websocketUpgrade()).isTrue();
        assertThat(upstream.uri()).isEqualTo("/ws");
        assertThat(upstream.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN);
        assertThat(upstream.cookie()).isNull();
    }

    @Test
    @DisplayName("Should rewrite /ws/alert compatibility alias to /ws on safety-service with Bearer JWT")
    void wsAlertAlias_authenticatedSession_rewritesToSafetyWsWithBearerJwt() {
        List<String> received = executeAuthenticatedStompExchange("/ws/alert", "/topic/alerts/live");

        assertThat(received).hasSize(2);
        assertThat(received.get(0)).contains("server:safety-service");

        CapturedRequest upstream = safetyWsServer.lastRequest();
        assertThat(upstream).isNotNull();
        assertThat(upstream.uri()).isEqualTo("/ws");
        assertThat(upstream.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN);
    }

    @Test
    @DisplayName("Should rewrite /ws/emergency compatibility alias to /ws on safety-service with Bearer JWT")
    void wsEmergencyAlias_authenticatedSession_rewritesToSafetyWsWithBearerJwt() {
        List<String> received = executeAuthenticatedStompExchange("/ws/emergency", "/topic/emergency/incidents");

        assertThat(received).hasSize(2);
        assertThat(received.get(0)).contains("server:safety-service");

        CapturedRequest upstream = safetyWsServer.lastRequest();
        assertThat(upstream).isNotNull();
        assertThat(upstream.uri()).isEqualTo("/ws");
        assertThat(upstream.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN);
    }

    @Test
    @DisplayName("Should preserve SockJS/subpath segments when rewriting /ws/telemetry/** to /ws/**")
    void wsTelemetry_subpathRewrite_preservesTrailingSubpathAfterWs() {
        List<String> received = executeAuthenticatedStompExchange("/ws/telemetry/123/abc/websocket", "/topic/telemetry/live");

        assertThat(received).hasSize(2);
        assertThat(received.get(1)).contains("path:/ws/123/abc/websocket");

        CapturedRequest upstream = telemetryWsServer.lastRequest();
        assertThat(upstream).isNotNull();
        assertThat(upstream.uri()).isEqualTo("/ws/123/abc/websocket");
        assertThat(upstream.authorization()).isEqualTo("Bearer " + BffTestSupport.TEST_ACCESS_TOKEN);
    }

    private List<String> executeAuthenticatedStompExchange(String wsPath, String topicDestination) {
        List<String> receivedFrames = new CopyOnWriteArrayList<>();
        HttpHeaders headers = new HttpHeaders();
        headers.add(HttpHeaders.COOKIE, "SESSION=" + sessionId);
        headers.add(HttpHeaders.ORIGIN, "http://backoffice.utm.local:8081");

        WebSocketHandler handler = new WebSocketHandler() {
            @Override
            public List<String> getSubProtocols() {
                return List.of("v12.stomp", "v11.stomp", "v10.stomp");
            }

            @Override
            public Mono<Void> handle(WebSocketSession session) {
                String connectFrame = "CONNECT\naccept-version:1.2\nhost:backoffice.utm.local\n\n\0";
                String subscribeFrame = "SUBSCRIBE\nid:sub-1\ndestination:" + topicDestination + "\n\n\0";

                Mono<Void> send = session.send(Flux.just(
                        session.textMessage(connectFrame),
                        session.textMessage(subscribeFrame)));

                Mono<Void> receive = session.receive()
                        .map(WebSocketMessage::getPayloadAsText)
                        .doOnNext(receivedFrames::add)
                        .take(2)
                        .then();

                return send.then(receive);
            }
        };

        webSocketClient.execute(URI.create("ws://127.0.0.1:" + port + wsPath), headers, handler)
                .block(Duration.ofSeconds(10));
        return receivedFrames;
    }
}
