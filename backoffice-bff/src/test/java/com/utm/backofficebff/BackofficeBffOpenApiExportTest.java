package com.utm.backofficebff;

import com.utm.starter.openapi.OpenApiSpecExporter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers;
import org.springframework.test.web.reactive.server.WebTestClient;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("openapi-export")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.session.store-type=none",
                "management.health.redis.enabled=false",
                "spring.security.oauth2.client.registration.backoffice-bff.client-secret=test-secret"
        })
@Import(BffTestSupport.InMemorySessionTestConfig.class)
@DisplayName("Offline OpenAPI Export: backoffice-bff")
class BackofficeBffOpenApiExportTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    @DisplayName("Exports deterministic offline OpenAPI v3 spec to contracts/openapi/backoffice-bff.json")
    void exportOpenApiSpec() throws Exception {
        WebTestClient client = WebTestClient.bindToApplicationContext(applicationContext)
                .apply(SecurityMockServerConfigurers.springSecurity())
                .configureClient()
                .responseTimeout(Duration.ofSeconds(30))
                .build();

        byte[] body = client.mutateWith(SecurityMockServerConfigurers.mockOAuth2Login())
                .get()
                .uri("/v3/api-docs")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .returnResult()
                .getResponseBody();

        assertThat(body).isNotNull();
        String rawJson = new String(body, StandardCharsets.UTF_8);

        Path exported = OpenApiSpecExporter.exportToContracts(rawJson, "backoffice-bff.json");
        String content = Files.readString(exported, StandardCharsets.UTF_8);

        assertThat(content).contains("\"openapi\" : \"3.");
        assertThat(content).contains("\"/authentication/user\"");
        assertThat(content).contains("\"/authentication/session\"");
        assertThat(content).contains("\"/api/v1/bff/alerts/live-feed\"");
        assertThat(content).contains("\"/api/v1/bff/flights/{id}/replay-dossier\"");
        assertThat(content).contains("\"/api/v1/bff/dashboard/snapshot\"");
        assertThat(content).contains("\"/api/v1/bff/auth/capabilities\"");
        assertThat(content).doesNotContain("/api/api/v1");
        assertThat(content).doesNotContain("\"*/*\"");
        assertThat(content).doesNotContain("\r\n");
        assertThat(Files.size(exported)).isLessThan(OpenApiSpecExporter.MAX_SPEC_BYTES);
    }
}
