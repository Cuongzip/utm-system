package com.utm.starter.autoconfigure;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.security.OAuthFlow;
import io.swagger.v3.oas.models.security.OAuthFlows;
import io.swagger.v3.oas.models.security.Scopes;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.util.List;
import java.util.Locale;

@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass({OpenAPI.class, OpenApiCustomizer.class})
@EnableConfigurationProperties(UtmOpenApiProperties.class)
public class UtmOpenApiAutoConfiguration {

    private static final String APPLICATION_JSON = "application/json";
    private static final String WILDCARD_MEDIA_TYPE = "*/*";

    @Bean
    @ConditionalOnMissingBean(OpenAPI.class)
    public OpenAPI utmOpenApi(
            UtmOpenApiProperties properties,
            @Value("${spring.application.name:utm-service}") String applicationName,
            @Value("${server.servlet.context-path:}") String contextPath,
            @Value("${springdoc.oauthflow.authorization-url:http://localhost:8080/realms/UTM/protocol/openid-connect/auth}") String authorizationUrl,
            @Value("${springdoc.oauthflow.token-url:http://localhost:8080/realms/UTM/protocol/openid-connect/token}") String tokenUrl) {
        String title = (properties.getTitle() != null && !properties.getTitle().isBlank())
                ? properties.getTitle()
                : formatServiceTitle(applicationName);
        String description = (properties.getDescription() != null && !properties.getDescription().isBlank())
                ? properties.getDescription()
                : title + " documentation";
        String version = (properties.getVersion() != null && !properties.getVersion().isBlank())
                ? properties.getVersion()
                : "1.0";
        String schemeName = (properties.getSecuritySchemeName() != null && !properties.getSecuritySchemeName().isBlank())
                ? properties.getSecuritySchemeName()
                : "oauth2_bearer";
        String scope = (properties.getOauthScope() != null && !properties.getOauthScope().isBlank())
                ? properties.getOauthScope()
                : "openid";

        OAuthFlow authorizationCodeFlow = new OAuthFlow()
                .authorizationUrl(authorizationUrl)
                .tokenUrl(tokenUrl)
                .scopes(new Scopes().addString(scope, scope));

        SecurityScheme oauth2Scheme = new SecurityScheme()
                .type(SecurityScheme.Type.OAUTH2)
                .flows(new OAuthFlows().authorizationCode(authorizationCodeFlow));

        OpenAPI openApi = new OpenAPI()
                .info(new Info().title(title).description(description).version(version))
                .components(new Components().addSecuritySchemes(schemeName, oauth2Scheme))
                .addSecurityItem(new SecurityRequirement().addList(schemeName));

        String serverUrl = contextPath != null ? contextPath : "";
        openApi.setServers(List.of(new Server().url(serverUrl).description("Default Server URL")));
        return openApi;
    }

    @Bean(name = "utmJsonMediaTypeOpenApiCustomizer")
    @ConditionalOnMissingBean(name = "utmJsonMediaTypeOpenApiCustomizer")
    public OpenApiCustomizer utmJsonMediaTypeOpenApiCustomizer() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }
            for (PathItem pathItem : openApi.getPaths().values()) {
                for (Operation operation : pathItem.readOperations()) {
                    if (operation.getRequestBody() != null) {
                        normalizeContentToJson(operation.getRequestBody().getContent());
                    }
                    if (operation.getResponses() != null) {
                        operation.getResponses().values().forEach(
                                response -> normalizeContentToJson(response.getContent()));
                    }
                }
            }
        };
    }

    static void normalizeContentToJson(Content content) {
        if (content == null || !content.containsKey(WILDCARD_MEDIA_TYPE)) {
            return;
        }
        MediaType wildcard = content.remove(WILDCARD_MEDIA_TYPE);
        if (!content.containsKey(APPLICATION_JSON) && wildcard != null) {
            content.addMediaType(APPLICATION_JSON, wildcard);
        }
    }

    static String formatServiceTitle(String applicationName) {
        if (applicationName == null || applicationName.isBlank()) {
            return "UTM Service API";
        }
        String[] parts = applicationName.trim().split("[-_\\s]+");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isBlank()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            String lower = part.toLowerCase(Locale.ROOT);
            sb.append(Character.toUpperCase(lower.charAt(0))).append(lower.substring(1));
        }
        sb.append(" Service API");
        return sb.toString();
    }
}
