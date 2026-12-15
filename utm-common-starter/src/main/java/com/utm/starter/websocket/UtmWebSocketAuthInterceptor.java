package com.utm.starter.websocket;

import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.security.Principal;
import java.util.List;

@Slf4j
public class UtmWebSocketAuthInterceptor implements ChannelInterceptor {

    private final JwtDecoder jwtDecoder;
    private final JwtAuthenticationConverter jwtAuthenticationConverter;
    private final boolean requireAuth;

    public UtmWebSocketAuthInterceptor(
            JwtDecoder jwtDecoder,
            JwtAuthenticationConverter jwtAuthenticationConverter,
            boolean requireAuth) {
        this.jwtDecoder = jwtDecoder;
        this.jwtAuthenticationConverter = jwtAuthenticationConverter;
        this.requireAuth = requireAuth;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            return message;
        }

        StompCommand command = accessor.getCommand();
        if (StompCommand.CONNECT.equals(command)) {
            String token = extractToken(accessor);
            if (token != null && !token.isBlank()) {
                try {
                    Jwt jwt = jwtDecoder.decode(token);
                    var authentication = jwtAuthenticationConverter.convert(jwt);
                    accessor.setUser(authentication);
                } catch (Exception ex) {
                    log.warn("Invalid JWT token during WebSocket STOMP CONNECT: {}", ex.getMessage());
                    throw new MessageDeliveryException(message, "Unauthorized WebSocket STOMP CONNECT: invalid JWT token", ex);
                }
            } else if (!isAuthenticatedPrincipal(accessor.getUser()) && requireAuth) {
                log.warn("Rejected unauthenticated WebSocket STOMP CONNECT: missing bearer token and HTTP upgrade principal");
                throw new MessageDeliveryException(message, "Unauthorized WebSocket STOMP CONNECT: authentication required");
            }
        } else if (StompCommand.SUBSCRIBE.equals(command)) {
            if (requireAuth && !isAuthenticatedPrincipal(accessor.getUser())) {
                log.warn("Rejected unauthenticated WebSocket STOMP SUBSCRIBE to {}", accessor.getDestination());
                throw new MessageDeliveryException(message, "Unauthorized WebSocket STOMP SUBSCRIBE: authentication required");
            }
        }
        return message;
    }

    private boolean isAuthenticatedPrincipal(Principal user) {
        return user instanceof Authentication authentication
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }

    private String extractToken(StompHeaderAccessor accessor) {
        List<String> authHeaders = accessor.getNativeHeader("Authorization");
        if (authHeaders != null && !authHeaders.isEmpty()) {
            String header = authHeaders.getFirst();
            if (header != null && header.startsWith("Bearer ")) {
                return header.substring(7);
            }
            return header;
        }
        List<String> tokenHeaders = accessor.getNativeHeader("token");
        if (tokenHeaders != null && !tokenHeaders.isEmpty()) {
            return tokenHeaders.getFirst();
        }
        List<String> accessTokenHeaders = accessor.getNativeHeader("access_token");
        if (accessTokenHeaders != null && !accessTokenHeaders.isEmpty()) {
            return accessTokenHeaders.getFirst();
        }
        String passcode = accessor.getPasscode();
        if (passcode != null && !passcode.isBlank()) {
            return passcode;
        }
        return null;
    }
}
