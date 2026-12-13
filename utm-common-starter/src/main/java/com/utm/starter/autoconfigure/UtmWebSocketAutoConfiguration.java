package com.utm.starter.autoconfigure;

import com.utm.starter.websocket.UtmWebSocketAuthInterceptor;
import com.utm.starter.websocket.UtmWebSocketProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import java.util.Arrays;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass({WebSocketMessageBrokerConfigurer.class, StompHeaderAccessor.class})
@ConditionalOnProperty(prefix = "utm.websocket.stomp", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(UtmWebSocketProperties.class)
public class UtmWebSocketAutoConfiguration {

    @Bean
    @ConditionalOnClass({JwtDecoder.class, JwtAuthenticationConverter.class})
    @ConditionalOnBean({JwtDecoder.class, JwtAuthenticationConverter.class})
    @ConditionalOnMissingBean(name = {"webSocketAuthInterceptor", "utmWebSocketAuthInterceptor"})
    public UtmWebSocketAuthInterceptor utmWebSocketAuthInterceptor(
            JwtDecoder jwtDecoder,
            JwtAuthenticationConverter jwtAuthenticationConverter,
            UtmWebSocketProperties properties) {
        return new UtmWebSocketAuthInterceptor(jwtDecoder, jwtAuthenticationConverter, properties.isRequireAuth());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingBean(WebSocketMessageBrokerConfigurer.class)
    @EnableWebSocketMessageBroker
    static class UtmStompBrokerConfiguration implements WebSocketMessageBrokerConfigurer {

        private final UtmWebSocketProperties properties;
        private final ObjectProvider<UtmWebSocketAuthInterceptor> authInterceptorProvider;

        UtmStompBrokerConfiguration(
                UtmWebSocketProperties properties,
                ObjectProvider<UtmWebSocketAuthInterceptor> authInterceptorProvider) {
            this.properties = properties;
            this.authInterceptorProvider = authInterceptorProvider;
        }

        @Override
        public void configureMessageBroker(MessageBrokerRegistry registry) {
            registry.enableSimpleBroker(properties.getBrokerPrefix());
            registry.setApplicationDestinationPrefixes(properties.getApplicationPrefix());
        }

        @Override
        public void registerStompEndpoints(StompEndpointRegistry registry) {
            String[] origins = Arrays.stream(properties.getAllowedOriginPatterns().split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toArray(String[]::new);
            registry.addEndpoint(properties.getEndpoint())
                    .setAllowedOriginPatterns(origins);
            if (properties.isSockJsEnabled()) {
                registry.addEndpoint(properties.getEndpoint())
                        .setAllowedOriginPatterns(origins)
                        .withSockJS();
            }
        }

        @Override
        public void configureWebSocketTransport(WebSocketTransportRegistration registry) {
            registry.setSendTimeLimit(properties.getSendTimeLimitMs());
            registry.setSendBufferSizeLimit(properties.getSendBufferSizeLimitBytes());
            registry.setMessageSizeLimit(properties.getMessageSizeLimitBytes());
        }

        @Override
        public void configureClientInboundChannel(ChannelRegistration registration) {
            UtmWebSocketAuthInterceptor interceptor = authInterceptorProvider.getIfAvailable();
            if (interceptor != null) {
                registration.interceptors(interceptor);
            }
        }
    }
}
