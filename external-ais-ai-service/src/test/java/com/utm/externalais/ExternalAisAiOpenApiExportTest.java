package com.utm.externalais;

import com.utm.starter.autoconfigure.UtmOpenApiAutoConfiguration;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.starter.config.WebMvcConfig;
import com.utm.starter.openapi.OpenApiControllerMockRegistrar;
import com.utm.starter.openapi.OpenApiSpecExporter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.configuration.SpringDocPageableConfiguration;
import org.springdoc.core.configuration.SpringDocSecurityConfiguration;
import org.springdoc.core.configuration.SpringDocSortConfiguration;
import org.springdoc.core.configuration.SpringDocSpecPropertiesConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Tag("openapi-export")
@SpringBootTest(
        classes = ExternalAisAiOpenApiExportTest.ExportSliceApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "spring.main.web-application-type=servlet",
                "spring.application.name=external-ais-ai-service",
                "springdoc.packages-to-scan=com.utm.externalais"
        })
@DisplayName("Offline OpenAPI Export: external-ais-ai-service")
class ExternalAisAiOpenApiExportTest {

    @Autowired
    private WebApplicationContext context;

    @Test
    @DisplayName("Exports deterministic offline OpenAPI v3 spec to contracts/openapi/external-ais-ai.json")
    void exportOpenApiSpec() throws Exception {
        MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
        String rawJson = mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        Path exported = OpenApiSpecExporter.exportToContracts(rawJson, "external-ais-ai.json");
        String content = Files.readString(exported, StandardCharsets.UTF_8);

        assertThat(content).contains("\"openapi\" : \"3.");
        assertThat(content).contains("\"/api/v1/weather/metar\"");
        assertThat(content).contains("\"/api/v1/adsb/aircraft\"");
        assertThat(content).contains("\"/api/v1/briefing/flight/{id}\"");
        assertThat(content).contains("\"/api/v1/copilot/chat\"");
        assertThat(content).doesNotContain("\"*/*\"");
        assertThat(content).doesNotContain("\r\n");
        assertThat(Files.size(exported)).isLessThan(OpenApiSpecExporter.MAX_SPEC_BYTES);
    }

    @SpringBootConfiguration
    @Import({CommonJacksonConfig.class, WebMvcConfig.class})
    @ImportAutoConfiguration({
            JacksonAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class,
            ValidationAutoConfiguration.class,
            SpringDocConfiguration.class,
            SpringDocConfigProperties.class,
            SpringDocWebMvcConfiguration.class,
            MultipleOpenApiSupportConfiguration.class,
            SpringDocSpecPropertiesConfiguration.class,
            SpringDocSecurityConfiguration.class,
            SpringDocPageableConfiguration.class,
            SpringDocSortConfiguration.class,
            UtmOpenApiAutoConfiguration.class
    })
    @ComponentScan(
            basePackages = "com.utm.externalais",
            useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = RestController.class))
    static class ExportSliceApplication {

        @Bean
        static OpenApiControllerMockRegistrar openApiControllerMockRegistrar() {
            return new OpenApiControllerMockRegistrar("com.utm.externalais", Mockito::mock);
        }
    }
}
