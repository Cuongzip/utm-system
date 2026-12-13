package com.utm.starter.security;

import com.utm.starter.autoconfigure.UtmSecurityAutoConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: PublicEndpoint & UtmSecurityAutoConfiguration")
class PublicEndpointTest {

    static class SampleController {
        @PublicEndpoint(reason = "Public aviation map tiles")
        public void getPublicTile() {
        }
    }

    @Test
    @DisplayName("Should expose permitAll PreAuthorize meta-annotation and optional reason")
    void publicEndpoint_annotatedMethod_resolvesPermitAllPreAuthorize() throws NoSuchMethodException {
        Method method = SampleController.class.getMethod("getPublicTile");
        PublicEndpoint publicEndpoint = method.getAnnotation(PublicEndpoint.class);
        PreAuthorize mergedPreAuthorize = AnnotatedElementUtils.findMergedAnnotation(method, PreAuthorize.class);

        assertThat(publicEndpoint).isNotNull();
        assertThat(publicEndpoint.reason()).isEqualTo("Public aviation map tiles");
        assertThat(mergedPreAuthorize).isNotNull();
        assertThat(mergedPreAuthorize.value()).isEqualTo("permitAll()");
    }

    @Test
    @DisplayName("Should convert Keycloak realm_access roles into ROLE_-prefixed GrantedAuthorities")
    void jwtAuthenticationConverter_keycloakRoles_mapsToRoleAuthorities() {
        UtmSecurityAutoConfiguration config = new UtmSecurityAutoConfiguration();
        JwtAuthenticationConverter converter = config.jwtAuthenticationConverterForKeycloak();
        Jwt jwt = new Jwt(
                "token-value",
                Instant.now(),
                Instant.now().plusSeconds(300),
                Map.of("alg", "RS256"),
                Map.of(
                        "sub", "user-123",
                        "realm_access", Map.of("roles", List.of("admin", "atc"))
                )
        );

        var authentication = converter.convert(jwt);
        assertThat(authentication).isNotNull();
        assertThat(authentication.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains("ROLE_admin", "ROLE_atc")
                .doesNotContain("ROLE_operator");
    }

    @Test
    @DisplayName("Should back off UtmSecurityAutoConfiguration completely in Reactive WebFlux applications")
    void reactiveContext_webFluxApp_doesNotLoadServletSecurityAutoConfig() {
        new ReactiveWebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(UtmSecurityAutoConfiguration.class))
                .run(context -> {
                    assertThat(context).doesNotHaveBean(UtmSecurityAutoConfiguration.class);
                    assertThat(context).doesNotHaveBean("jwtAuthenticationConverterForKeycloak");
                });
    }
}
