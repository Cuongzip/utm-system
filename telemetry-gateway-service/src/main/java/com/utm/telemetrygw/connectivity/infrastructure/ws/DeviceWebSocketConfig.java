package com.utm.telemetrygw.connectivity.infrastructure.ws;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.ServletWebSocketHandlerRegistry;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
@RequiredArgsConstructor
public class DeviceWebSocketConfig implements WebSocketConfigurer {

    private final WebSocketProtocolAdapter webSocketProtocolAdapter;
    private final DeviceHandshakeInterceptor deviceHandshakeInterceptor;

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        if (registry instanceof ServletWebSocketHandlerRegistry servletRegistry) {
            servletRegistry.setOrder(0);
        }
        registry.addHandler(webSocketProtocolAdapter, "/ws/devices")
                .addInterceptors(deviceHandshakeInterceptor)
                .setAllowedOriginPatterns("*");
    }
}
