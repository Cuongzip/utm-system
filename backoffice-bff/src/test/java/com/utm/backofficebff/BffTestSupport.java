package com.utm.backofficebff;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.server.context.WebSessionServerSecurityContextRepository;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebExchangeDecorator;
import org.springframework.web.server.WebSession;
import org.springframework.web.server.session.DefaultWebSessionManager;
import org.springframework.web.server.session.InMemoryWebSessionStore;
import org.springframework.web.server.session.WebSessionIdResolver;
import org.springframework.web.server.session.WebSessionManager;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.WebsocketServerSpec;
import reactor.core.publisher.Sinks;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

final class BffTestSupport {

    static final String REGISTRATION_ID = "backoffice-bff";
    static final String TEST_ACCESS_TOKEN = "bff-test-access-token";

    private BffTestSupport() {
    }

    record CapturedRequest(
            String serviceName,
            String method,
            String uri,
            String authorization,
            String cookie,
            String subProtocol,
            boolean websocketUpgrade) {
    }

    static final class MockUpstreamServer implements AutoCloseable {
        private final String serviceName;
        private final CopyOnWriteArrayList<CapturedRequest> requests = new CopyOnWriteArrayList<>();
        private final DisposableServer server;

        MockUpstreamServer(String serviceName, boolean enableWebSocket) {
            this.serviceName = serviceName;
            this.server = HttpServer.create()
                    .host("127.0.0.1")
                    .port(0)
                    .handle((req, res) -> {
                        boolean isUpgrade = "websocket".equalsIgnoreCase(req.requestHeaders().get("Upgrade"));
                        String auth = req.requestHeaders().get("Authorization");
                        String cookie = req.requestHeaders().get("Cookie");
                        String subProtocol = req.requestHeaders().get("Sec-WebSocket-Protocol");
                        requests.add(new CapturedRequest(
                                serviceName,
                                req.method().name(),
                                req.uri(),
                                auth,
                                cookie,
                                subProtocol,
                                isUpgrade));

                        if (enableWebSocket && isUpgrade) {
                            if (auth == null || !auth.startsWith("Bearer ")) {
                                return res.status(401).send();
                            }
                            WebsocketServerSpec spec = WebsocketServerSpec.builder()
                                    .protocols("v12.stomp,v11.stomp,v10.stomp")
                                    .build();
                            return res.sendWebsocket((wsInbound, wsOutbound) -> {
                                Sinks.Many<String> outbound = Sinks.many().unicast().onBackpressureBuffer();
                                wsInbound.receive()
                                        .asString()
                                        .subscribe(
                                                frame -> {
                                                    if (frame.startsWith("CONNECT")) {
                                                        outbound.tryEmitNext("CONNECTED\nversion:1.2\nserver:" + serviceName + "\n\n\0");
                                                    } else {
                                                        outbound.tryEmitNext("MESSAGE\nservice:" + serviceName + "\npath:" + req.uri() + "\n\n" + frame + "\0");
                                                    }
                                                },
                                                outbound::tryEmitError,
                                                outbound::tryEmitComplete);
                                return wsOutbound.sendString(outbound.asFlux()).then();
                            }, spec);
                        }

                        String body = "{\"service\":\"" + serviceName + "\",\"path\":\"" + req.uri() + "\"}";
                        return res.status(200)
                                .header("Content-Type", "application/json")
                                .sendString(Mono.just(body));
                    })
                    .bindNow();
        }

        String httpUrl() {
            return "http://127.0.0.1:" + server.port();
        }

        String wsUrl() {
            return "ws://127.0.0.1:" + server.port();
        }

        List<CapturedRequest> requests() {
            return List.copyOf(requests);
        }

        CapturedRequest lastRequest() {
            if (requests.isEmpty()) {
                return null;
            }
            return requests.get(requests.size() - 1);
        }

        void clear() {
            requests.clear();
        }

        @Override
        public void close() {
            server.disposeNow();
        }
    }

    static String createAuthenticatedSession(
            InMemoryWebSessionStore sessionStore,
            ReactiveClientRegistrationRepository clientRegistrationRepository,
            ServerOAuth2AuthorizedClientRepository authorizedClientRepository) {
        return createAuthenticatedSession(
                sessionStore,
                clientRegistrationRepository,
                authorizedClientRepository,
                "admin",
                List.of("admin", "atc"));
    }

    static String createAuthenticatedSession(
            InMemoryWebSessionStore sessionStore,
            ReactiveClientRegistrationRepository clientRegistrationRepository,
            ServerOAuth2AuthorizedClientRepository authorizedClientRepository,
            String username,
            List<String> roles) {
        WebSession session = sessionStore.createWebSession().block();
        if (session == null) {
            throw new IllegalStateException("Failed to create test WebSession");
        }

        List<SimpleGrantedAuthority> authorities = roles.stream()
                .map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                .toList();

        OAuth2User principal = new DefaultOAuth2User(
                authorities,
                Map.of(
                        "sub", "user-" + username,
                        "preferred_username", username,
                        "email", username + "@utm.local",
                        "name", "UTM " + username.substring(0, 1).toUpperCase() + username.substring(1),
                        "orgId", "org-central-01",
                        "realm_access", Map.of("roles", roles)),
                "preferred_username");

        OAuth2AuthenticationToken authToken = new OAuth2AuthenticationToken(
                principal,
                principal.getAuthorities(),
                REGISTRATION_ID);

        session.getAttributes().put(
                WebSessionServerSecurityContextRepository.DEFAULT_SPRING_SECURITY_CONTEXT_ATTR_NAME,
                new SecurityContextImpl(authToken));

        ClientRegistration registration = clientRegistrationRepository
                .findByRegistrationId(REGISTRATION_ID)
                .block();
        if (registration == null) {
            throw new IllegalStateException("Missing client registration: " + REGISTRATION_ID);
        }

        OAuth2AccessToken accessToken = new OAuth2AccessToken(
                OAuth2AccessToken.TokenType.BEARER,
                TEST_ACCESS_TOKEN,
                Instant.now().minusSeconds(10),
                Instant.now().plusSeconds(3600),
                Set.of("openid", "profile", "email", "roles"));
        OAuth2AuthorizedClient authorizedClient = new OAuth2AuthorizedClient(
                registration,
                authToken.getName(),
                accessToken);

        MockServerWebExchange baseExchange = MockServerWebExchange.from(MockServerHttpRequest.get("/"));
        ServerWebExchange sessionExchange = new ServerWebExchangeDecorator(baseExchange) {
            @Override
            public Mono<WebSession> getSession() {
                return Mono.just(session);
            }

            @Override
            public ServerHttpResponse getResponse() {
                return baseExchange.getResponse();
            }
        };

        authorizedClientRepository.saveAuthorizedClient(authorizedClient, authToken, sessionExchange).block();
        session.save().block();
        return session.getId();
    }

    @TestConfiguration
    static class InMemorySessionTestConfig {

        @Bean
        @Primary
        InMemoryWebSessionStore inMemoryWebSessionStore() {
            return new InMemoryWebSessionStore();
        }

        @Bean
        @Primary
        WebSessionManager webSessionManager(
                InMemoryWebSessionStore sessionStore,
                WebSessionIdResolver webSessionIdResolver) {
            DefaultWebSessionManager manager = new DefaultWebSessionManager();
            manager.setSessionStore(sessionStore);
            manager.setSessionIdResolver(webSessionIdResolver);
            return manager;
        }
    }
}
