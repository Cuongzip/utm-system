package com.utm.backofficebff;

import com.utm.backofficebff.config.AuthExceptionHandler;
import com.utm.backofficebff.config.SecurityConfig;
import com.utm.backofficebff.controller.AuthenticationController;
import com.utm.backofficebff.viewmodel.AuthSessionVm;
import com.utm.backofficebff.viewmodel.AuthenticatedUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.ClientAuthorizationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2UserAuthority;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebSession;
import org.springframework.web.server.session.WebSessionIdResolver;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.session.store-type=none",
                "management.health.redis.enabled=false",
                "spring.security.oauth2.client.registration.backoffice-bff.client-secret=test-secret"
        })
@Import(BffTestSupport.InMemorySessionTestConfig.class)
@DisplayName("Security & Controller Tests: Backoffice-BFF Auth Entry Points, Cookie Policy & Role Mapping")
class BackofficeBffSecurityAndAuthTest {

    @LocalServerPort
    private int port;

    @Autowired
    private SecurityConfig securityConfig;

    @Autowired
    private AuthExceptionHandler authExceptionHandler;

    @Autowired
    private AuthenticationController authenticationController;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Test
    @DisplayName("Should return 401 Unauthorized for unauthenticated /api/v1/** requests even when Accept includes text/html")
    void unauthenticatedApiRequest_canonical_returns401EvenWithHtmlAccept() {
        for (String path : List.of("/api/v1/flights", "/api/v1/drones", "/api/v1/conflicts/active")) {
            webTestClient.get()
                    .uri(path)
                    .header(HttpHeaders.ACCEPT, "text/html,application/xhtml+xml,*/*")
                    .exchange()
                    .expectStatus().isUnauthorized()
                    .expectHeader().doesNotExist(HttpHeaders.LOCATION);
        }
    }

    @Test
    @DisplayName("Should return 401 Unauthorized for unauthenticated /authentication/user requests")
    void unauthenticatedAuthenticationUser_returns401Unauthorized() {
        webTestClient.get()
                .uri("/authentication/user")
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().doesNotExist(HttpHeaders.LOCATION);
    }

    @Test
    @DisplayName("Should redirect unauthenticated browser HTML page navigations to Keycloak OAuth2 login")
    void unauthenticatedBrowserNavigation_withHtmlAccept_redirectsToOAuth2Login() {
        webTestClient.get()
                .uri("/dashboard")
                .header(HttpHeaders.ACCEPT, "text/html,application/xhtml+xml")
                .exchange()
                .expectStatus().isFound()
                .expectHeader().valueEquals(HttpHeaders.LOCATION, "/oauth2/authorization/backoffice-bff");
    }

    @Test
    @DisplayName("Should return 401 Unauthorized for unauthenticated non-HTML Accept */* requests to page routes")
    void unauthenticatedNonHtmlRequest_toDashboard_returns401NotRedirect() {
        webTestClient.get()
                .uri("/dashboard")
                .header(HttpHeaders.ACCEPT, MediaType.ALL_VALUE)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().doesNotExist(HttpHeaders.LOCATION);
    }

    @Test
    @DisplayName("Should configure SESSION cookie with HttpOnly, SameSite=Lax, and root path")
    void sessionCookieResolver_enforcesSessionNameHttpOnlySameSiteLaxAndRootPath() {
        WebSessionIdResolver resolver = securityConfig.webSessionIdResolver();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/"));

        resolver.setSessionId(exchange, "session-abc-123");

        ResponseCookie cookie = exchange.getResponse().getCookies().getFirst("SESSION");
        assertThat(cookie).isNotNull();
        assertThat(cookie.getValue()).isEqualTo("session-abc-123");
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
        assertThat(cookie.getPath()).isEqualTo("/");
    }

    @Test
    @DisplayName("Should invalidate session and return 401 JSON when OAuth2 token refresh fails on /api/** or /ws/**")
    void authExceptionHandler_expiredOAuth2OnApiOrWs_invalidatesSessionAndReturns401Json() {
        ClientAuthorizationException expiredToken = new ClientAuthorizationException(
                new OAuth2Error("invalid_grant", "Refresh token expired", null),
                "backoffice-bff");

        for (String path : List.of("/api/v1/flights", "/ws/telemetry", "/ws/safety", "/authentication/user")) {
            MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path));
            WebSession session = exchange.getSession().block();
            assertThat(session).isNotNull();
            session.getAttributes().put("marker", "active");

            authExceptionHandler.handle(exchange, expiredToken).block();

            assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(exchange.getResponse().getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
            assertThat(exchange.getResponse().getHeaders().getLocation()).isNull();
            String body = exchange.getResponse().getBodyAsString().block();
            assertThat(body).contains("unauthorized").doesNotContain("Bearer");
        }
    }

    @Test
    @DisplayName("Should invalidate session and redirect to OAuth2 login when OAuth2 token refresh fails on UI page routes")
    void authExceptionHandler_expiredOAuth2OnPageRoute_invalidatesSessionAndRedirectsToLogin() {
        ClientAuthorizationException expiredToken = new ClientAuthorizationException(
                new OAuth2Error("invalid_grant", "Refresh token expired", null),
                "backoffice-bff");
        ServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/dashboard/flights"));

        authExceptionHandler.handle(exchange, expiredToken).block();

        assertThat(exchange.getResponse().getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(exchange.getResponse().getHeaders().getLocation())
                .hasToString("/oauth2/authorization/backoffice-bff");
    }

    @Test
    @DisplayName("Should map Keycloak realm_access roles to ROLE_ authorities and return sanitized AuthenticatedUser")
    void keycloakAuthoritiesMapper_andAuthenticationController_extractCanonicalRolesWithoutTokenLeak() {
        OAuth2UserAuthority authority = new OAuth2UserAuthority(Map.of(
                "preferred_username", "atc_hanoi",
                "realm_access", Map.of("roles", List.of("atc", "pilot"))));

        Collection<? extends GrantedAuthority> mapped = securityConfig
                .userAuthoritiesMapperForKeycloak()
                .mapAuthorities(List.of(authority));

        assertThat(mapped)
                .extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_atc", "ROLE_pilot");

        OAuth2User user = new DefaultOAuth2User(
                List.of(new SimpleGrantedAuthority("ROLE_atc")),
                Map.of(
                        "preferred_username", "atc_hanoi",
                        "email", "atc@utm.local",
                        "given_name", "Hanoi",
                        "family_name", "ATC",
                        "organizationId", "org-hn-01"),
                "preferred_username");

        AuthenticatedUser vm = authenticationController.user(user).getBody();
        assertThat(vm).isNotNull();
        assertThat(vm.username()).isEqualTo("atc_hanoi");
        assertThat(vm.email()).isEqualTo("atc@utm.local");
        assertThat(vm.fullName()).isEqualTo("Hanoi ATC");
        assertThat(vm.roles()).containsExactly("atc");
        assertThat(vm.orgId()).isEqualTo("org-hn-01");

        AuthenticatedUser anonymous = authenticationController.user(null).getBody();
        assertThat(anonymous).isNotNull();
        assertThat(anonymous.username()).isEqualTo("anonymous");
        assertThat(anonymous.roles()).isEmpty();

        AuthSessionVm authenticatedSession = authenticationController.session(user).getBody();
        assertThat(authenticatedSession).isNotNull();
        assertThat(authenticatedSession.authenticated()).isTrue();
        assertThat(authenticatedSession.user()).isNotNull();
        assertThat(authenticatedSession.user().username()).isEqualTo("atc_hanoi");
        assertThat(authenticatedSession.roles()).containsExactly("atc");
        assertThat(authenticatedSession.capabilities()).containsEntry("canAuthorizeFlight", true);
        assertThat(authenticatedSession.capabilities()).containsEntry("canDeleteAirspaceZone", false);

        AuthSessionVm anonymousSession = authenticationController.session(null).getBody();
        assertThat(anonymousSession).isNotNull();
        assertThat(anonymousSession.authenticated()).isFalse();
        assertThat(anonymousSession.user()).isNull();
        assertThat(anonymousSession.roles()).isEmpty();
        assertThat(anonymousSession.capabilities()).isEmpty();
    }

    @Test
    @DisplayName("Should return 200 OK unauthenticated session payload on /authentication/session without OAuth2 redirect")
    void unauthenticatedAuthenticationSession_returns200UnauthenticatedWithoutRedirect() {
        webTestClient.get()
                .uri("/authentication/session")
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().doesNotExist(HttpHeaders.LOCATION)
                .expectBody()
                .jsonPath("$.authenticated").isEqualTo(false)
                .jsonPath("$.roles").isEmpty();
    }
}
