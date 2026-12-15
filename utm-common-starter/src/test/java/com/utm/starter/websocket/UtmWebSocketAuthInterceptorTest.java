package com.utm.starter.websocket;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: UtmWebSocketAuthInterceptor (Layer 2 STOMP CONNECT & SUBSCRIBE Auth)")
class UtmWebSocketAuthInterceptorTest {

    @Mock
    private JwtDecoder jwtDecoder;

    @Mock
    private MessageChannel channel;

    private JwtAuthenticationConverter jwtAuthenticationConverter;
    private UtmWebSocketAuthInterceptor interceptor;

    @BeforeEach
    void setUp() {
        jwtAuthenticationConverter = new JwtAuthenticationConverter();
        interceptor = new UtmWebSocketAuthInterceptor(jwtDecoder, jwtAuthenticationConverter, true);
    }

    @Test
    @DisplayName("Should accept STOMP CONNECT when Layer 1 HTTP Upgrade already attached authenticated JwtAuthenticationToken")
    void connect_httpUpgradeJwtPrincipalWithoutStompHeader_allowsConnection() {
        JwtAuthenticationToken upgradePrincipal = authenticatedJwtToken("user-bff");
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setLeaveMutable(true);
        accessor.setUser(upgradePrincipal);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(message, channel);

        assertThat(result).isSameAs(message);
        assertThat(StompHeaderAccessor.wrap(result).getUser()).isSameAs(upgradePrincipal);
        verifyNoInteractions(jwtDecoder);
    }

    @Test
    @DisplayName("Should accept STOMP CONNECT with valid Authorization Bearer JWT header for direct M2M clients")
    void connect_validBearerTokenHeader_decodesAndSetsUser() {
        Jwt jwt = sampleJwt("m2m-client");
        when(jwtDecoder.decode("valid-m2m-jwt")).thenReturn(jwt);

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setLeaveMutable(true);
        accessor.setNativeHeader("Authorization", "Bearer valid-m2m-jwt");
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(message, channel);

        assertThat(result).isSameAs(message);
        assertThat(StompHeaderAccessor.wrap(result).getUser())
                .isInstanceOf(JwtAuthenticationToken.class);
        assertThat(StompHeaderAccessor.wrap(result).getUser().getName()).isEqualTo("m2m-client");
    }

    @Test
    @DisplayName("Should reject STOMP CONNECT when bearer token is invalid even if HTTP upgrade principal is present")
    void connect_invalidBearerToken_throwsMessageDeliveryException() {
        when(jwtDecoder.decode("tampered-token")).thenThrow(new JwtException("Invalid signature"));

        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setLeaveMutable(true);
        accessor.setUser(authenticatedJwtToken("user-bff"));
        accessor.setNativeHeader("Authorization", "Bearer tampered-token");
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(message, channel))
                .isInstanceOf(MessageDeliveryException.class)
                .hasMessageContaining("invalid JWT token");
    }

    @Test
    @DisplayName("Should reject unauthenticated STOMP CONNECT when both bearer token and HTTP upgrade principal are absent")
    void connect_unauthenticated_throwsMessageDeliveryException() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setLeaveMutable(true);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(message, channel))
                .isInstanceOf(MessageDeliveryException.class)
                .hasMessageContaining("authentication required");
    }

    @Test
    @DisplayName("Should reject STOMP CONNECT with AnonymousAuthenticationToken when requireAuth is true")
    void connect_anonymousPrincipal_throwsMessageDeliveryException() {
        AnonymousAuthenticationToken anonymous = new AnonymousAuthenticationToken(
                "key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setLeaveMutable(true);
        accessor.setUser(anonymous);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(message, channel))
                .isInstanceOf(MessageDeliveryException.class)
                .hasMessageContaining("authentication required");
    }

    @Test
    @DisplayName("Should allow STOMP SUBSCRIBE when session principal is an authenticated JwtAuthenticationToken")
    void subscribe_authenticatedPrincipal_allowsSubscription() {
        JwtAuthenticationToken principal = authenticatedJwtToken("user-atc");
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/telemetry/live");
        accessor.setUser(principal);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        Message<?> result = interceptor.preSend(message, channel);

        assertThat(result).isSameAs(message);
    }

    @Test
    @DisplayName("Should reject unauthenticated STOMP SUBSCRIBE with null principal when requireAuth is true")
    void subscribe_nullPrincipal_throwsMessageDeliveryException() {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/alerts/live");
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(message, channel))
                .isInstanceOf(MessageDeliveryException.class)
                .hasMessageContaining("Unauthorized WebSocket STOMP SUBSCRIBE");
    }

    @Test
    @DisplayName("Should reject STOMP SUBSCRIBE with AnonymousAuthenticationToken when requireAuth is true")
    void subscribe_anonymousPrincipal_throwsMessageDeliveryException() {
        AnonymousAuthenticationToken anonymous = new AnonymousAuthenticationToken(
                "key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS")));
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination("/topic/emergency/incidents");
        accessor.setUser(anonymous);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());

        assertThatThrownBy(() -> interceptor.preSend(message, channel))
                .isInstanceOf(MessageDeliveryException.class)
                .hasMessageContaining("Unauthorized WebSocket STOMP SUBSCRIBE");
    }

    private Jwt sampleJwt(String subject) {
        return new Jwt(
                "jwt-token-" + subject,
                Instant.now().minusSeconds(5),
                Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of("sub", subject, "realm_access", Map.of("roles", List.of("admin"))));
    }

    private JwtAuthenticationToken authenticatedJwtToken(String subject) {
        return new JwtAuthenticationToken(
                sampleJwt(subject),
                List.of(new SimpleGrantedAuthority("ROLE_admin")),
                subject);
    }
}
