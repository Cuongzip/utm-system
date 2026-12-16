package com.utm.starter.autoconfigure;

import com.utm.starter.openapi.OpenApiSpecExporter;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ReactiveWebApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: UtmOpenApiAutoConfiguration")
class UtmOpenApiAutoConfigurationTest {

    private final WebApplicationContextRunner servletRunner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(UtmOpenApiAutoConfiguration.class));

    private final ReactiveWebApplicationContextRunner reactiveRunner = new ReactiveWebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(UtmOpenApiAutoConfiguration.class));

    @Test
    @DisplayName("Should auto-configure OpenAPI 3 bean with OAuth2 scheme and context-path server in Servlet apps")
    void servletContext_defaultProperties_registersOpenApiAndJsonCustomizer() {
        servletRunner
                .withPropertyValues(
                        "spring.application.name=flight-ops",
                        "server.servlet.context-path=/flight",
                        "springdoc.oauthflow.authorization-url=http://localhost:8080/realms/UTM/protocol/openid-connect/auth",
                        "springdoc.oauthflow.token-url=http://localhost:8080/realms/UTM/protocol/openid-connect/token"
                )
                .run(context -> {
                    assertThat(context).hasSingleBean(OpenAPI.class);
                    assertThat(context).hasBean("utmJsonMediaTypeOpenApiCustomizer");

                    OpenAPI openApi = context.getBean(OpenAPI.class);
                    assertThat(openApi.getInfo().getTitle()).isEqualTo("Flight Ops Service API");
                    assertThat(openApi.getInfo().getVersion()).isEqualTo("1.0");
                    assertThat(openApi.getServers()).hasSize(1);
                    assertThat(openApi.getServers().getFirst().getUrl()).isEqualTo("/flight");
                    assertThat(openApi.getComponents().getSecuritySchemes()).containsKey("oauth2_bearer");
                    assertThat(openApi.getSecurity()).hasSize(1);
                });
    }

    @Test
    @DisplayName("Should normalize wildcard */* media types to application/json via OpenApiCustomizer")
    void jsonMediaTypeCustomizer_wildcardMediaType_replacesWithApplicationJson() {
        UtmOpenApiAutoConfiguration config = new UtmOpenApiAutoConfiguration();
        OpenApiCustomizer customizer = config.utmJsonMediaTypeOpenApiCustomizer();

        Content responseContent = new Content().addMediaType("*/*", new MediaType());
        ApiResponse response = new ApiResponse().description("OK").content(responseContent);
        Operation op = new Operation().responses(new ApiResponses().addApiResponse("200", response));
        OpenAPI openApi = new OpenAPI().paths(new Paths().addPathItem("/api/v1/test", new PathItem().get(op)));

        customizer.customise(openApi);

        Content normalized = openApi.getPaths().get("/api/v1/test").getGet()
                .getResponses().get("200").getContent();
        assertThat(normalized).containsKey("application/json");
        assertThat(normalized).doesNotContainKey("*/*");
    }

    @Test
    @DisplayName("Should coerce stringified numeric and boolean schema defaults to native JSON types")
    void jsonMediaTypeCustomizer_stringifiedDefaults_coercedToNativeTypes() {
        Schema<Object> ceiling = new Schema<>();
        ceiling.setType("number");
        ceiling.setDefault("120.0");

        Schema<Object> priority = new Schema<>();
        priority.setType("integer");
        priority.setDefault("10");

        Schema<Object> active = new Schema<>();
        active.setType("boolean");
        active.setDefault("true");

        ObjectSchema dto = new ObjectSchema();
        dto.addProperty("altitudeCeiling", ceiling);
        dto.addProperty("priority", priority);
        dto.addProperty("active", active);

        OpenAPI openApi = new OpenAPI()
                .components(new Components().addSchemas("ZonePostVm", dto));

        UtmOpenApiAutoConfiguration.normalizeOpenApiContract(openApi);

        assertThat(ceiling.getDefault()).isEqualTo(120.0d);
        assertThat(priority.getDefault()).isEqualTo(10L);
        assertThat(active.getDefault()).isEqualTo(Boolean.TRUE);
    }

    @Test
    @DisplayName("Should normalize servers to root slash and deterministically sort JSON with LF line endings")
    void specExporter_normalizeSpecJson_producesDeterministicSortedLfOutput() throws Exception {
        String raw = "{\"paths\":{\"/b\":{},\"/a\":{}},\"servers\":[{\"url\":\"http://localhost:54321\"}],\"tags\":[{\"name\":\"Z\"},{\"name\":\"A\"}]}";

        String normalized = OpenApiSpecExporter.normalizeSpecJson(raw);

        assertThat(normalized).doesNotContain("\r\n");
        assertThat(normalized).doesNotContain("54321");
        assertThat(normalized).contains("\"url\" : \"/\"");
        assertThat(normalized.indexOf("\"/a\"")).isLessThan(normalized.indexOf("\"/b\""));
        assertThat(normalized.indexOf("\"name\" : \"A\"")).isLessThan(normalized.indexOf("\"name\" : \"Z\""));
    }

    @Test
    @DisplayName("Should back off in Reactive WebFlux applications such as backoffice-bff")
    void reactiveContext_webFluxApp_doesNotRegisterServletOpenApiBeans() {
        reactiveRunner.run(context -> {
            assertThat(context).doesNotHaveBean(OpenAPI.class);
            assertThat(context).doesNotHaveBean("utmJsonMediaTypeOpenApiCustomizer");
        });
    }
}
