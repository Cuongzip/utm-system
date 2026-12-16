package com.utm.backofficebff.config;

import com.utm.starter.autoconfigure.UtmOpenApiAutoConfiguration;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class BffOpenApiConfig {

    @Bean
    public OpenAPI backofficeBffOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Backoffice BFF API")
                        .description("Reactive WebFlux aggregation and session-backed RBAC capability endpoints")
                        .version("1.0"))
                .servers(List.of(new Server().url("/").description("Default Server URL")));
    }

    @Bean
    public OpenApiCustomizer bffOpenApiContractCustomizer() {
        return UtmOpenApiAutoConfiguration::normalizeOpenApiContract;
    }
}
