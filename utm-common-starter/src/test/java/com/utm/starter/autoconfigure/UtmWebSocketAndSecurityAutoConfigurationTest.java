package com.utm.starter.autoconfigure;

import com.utm.starter.websocket.UtmWebSocketAuthInterceptor;
import com.utm.starter.websocket.UtmWebSocketProperties;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("AutoConfiguration Tests: UtmSecurityAutoConfiguration & UtmWebSocketAutoConfiguration (WS_REQUIRE_AUTH=true)")
class UtmWebSocketAndSecurityAutoConfigurationTest {

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    SecurityAutoConfiguration.class,
                    UtmSecurityAutoConfiguration.class,
                    UtmWebSocketAutoConfiguration.class))
            .withUserConfiguration(StubJwtDecoderConfig.class);

    @Test
    @DisplayName("Should default utm.websocket.require-auth to true and register UtmWebSocketAuthInterceptor")
    void webSocketAutoConfig_defaultProperties_enforcesRequireAuthTrue() {
        runner.withPropertyValues("utm.websocket.stomp.enabled=true")
                .run(context -> {
                    assertThat(context).hasSingleBean(UtmWebSocketProperties.class);
                    assertThat(context).hasSingleBean(UtmWebSocketAuthInterceptor.class);
                    assertThat(context.getBean(UtmWebSocketProperties.class).isRequireAuth()).isTrue();
                });
    }

    @Test
    @DisplayName("Should reject unauthenticated /ws and /ws/** with 401 and accept valid Bearer JWT with Principal")
    void securityFilterChain_wsEndpoint_rejectsAnonymousAndAuthenticatesBearerJwt() {
        runner.run(context -> {
            Filter springSecurityFilterChain = context.getBean("springSecurityFilterChain", Filter.class);
            MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                    .addFilters(springSecurityFilterChain)
                    .build();

            mockMvc.perform(get("/ws"))
                    .andExpect(status().isUnauthorized());

            mockMvc.perform(get("/ws/info"))
                    .andExpect(status().isUnauthorized());

            mockMvc.perform(get("/ws")
                            .header("Authorization", "Bearer valid-ws-jwt"))
                    .andExpect(status().isOk())
                    .andExpect(content().string("ws-principal:pilot-1"));

            mockMvc.perform(get("/actuator/health"))
                    .andExpect(status().isOk());
        });
    }

    @Test
    @DisplayName("Should permit /ws/devices when configured in utm.security.public-paths while keeping /ws protected")
    void securityFilterChain_deviceWsPublicPath_permitsDevicesOnlyAndProtectsStompWs() {
        runner.withPropertyValues(
                        "utm.security.public-paths[0]=/ws/devices",
                        "utm.security.public-paths[1]=/ws/devices/**")
                .run(context -> {
                    Filter springSecurityFilterChain = context.getBean("springSecurityFilterChain", Filter.class);
                    MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                            .addFilters(springSecurityFilterChain)
                            .build();

                    mockMvc.perform(get("/ws/devices"))
                            .andExpect(status().isOk())
                            .andExpect(content().string("device-handshake-reached"));

                    mockMvc.perform(get("/ws"))
                            .andExpect(status().isUnauthorized());
                });
    }

    @Configuration
    static class StubJwtDecoderConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> new Jwt(
                    token,
                    Instant.now().minusSeconds(5),
                    Instant.now().plusSeconds(300),
                    Map.of("alg", "RS256"),
                    Map.of("sub", "pilot-1", "realm_access", Map.of("roles", List.of("pilot"))));
        }

        @Bean
        CorsConfigurationSource corsConfigurationSource() {
            UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
            source.registerCorsConfiguration("/**", new CorsConfiguration().applyPermitDefaultValues());
            return source;
        }
    }

    @RestController
    static class ProbeController {
        @GetMapping("/ws")
        ResponseEntity<String> ws(Authentication authentication) {
            return ResponseEntity.ok("ws-principal:" + (authentication != null ? authentication.getName() : "none"));
        }

        @GetMapping("/ws/info")
        ResponseEntity<String> wsInfo() {
            return ResponseEntity.ok("ws-info");
        }

        @GetMapping("/ws/devices")
        ResponseEntity<String> wsDevices() {
            return ResponseEntity.ok("device-handshake-reached");
        }

        @GetMapping("/actuator/health")
        ResponseEntity<String> health() {
            return ResponseEntity.ok("UP");
        }
    }
}
