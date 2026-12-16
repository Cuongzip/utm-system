package com.utm.starter.autoconfigure;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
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

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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

        String serverUrl = (contextPath != null && !contextPath.isBlank()) ? contextPath : "/";
        openApi.setServers(List.of(new Server().url(serverUrl).description("Default Server URL")));
        return openApi;
    }

    @Bean(name = "utmJsonMediaTypeOpenApiCustomizer")
    @ConditionalOnMissingBean(name = "utmJsonMediaTypeOpenApiCustomizer")
    public OpenApiCustomizer utmJsonMediaTypeOpenApiCustomizer() {
        return UtmOpenApiAutoConfiguration::normalizeOpenApiContract;
    }

    public static void normalizeOpenApiContract(OpenAPI openApi) {
        if (openApi == null) {
            return;
        }
        Set<Schema<?>> visitedSchemas = Collections.newSetFromMap(new IdentityHashMap<>());
        if (openApi.getComponents() != null && openApi.getComponents().getSchemas() != null) {
            openApi.getComponents().getSchemas().values()
                    .forEach(schema -> normalizeSchemaDefaults(schema, visitedSchemas));
        }
        if (openApi.getPaths() == null) {
            return;
        }
        for (PathItem pathItem : openApi.getPaths().values()) {
            if (pathItem.getParameters() != null) {
                pathItem.getParameters().forEach(p -> normalizeParameterSchema(p, visitedSchemas));
            }
            for (Operation operation : pathItem.readOperations()) {
                if (operation.getParameters() != null) {
                    operation.getParameters().forEach(p -> normalizeParameterSchema(p, visitedSchemas));
                }
                if (operation.getRequestBody() != null) {
                    Content requestContent = operation.getRequestBody().getContent();
                    normalizeContentToJson(requestContent);
                    normalizeContentSchemas(requestContent, visitedSchemas);
                }
                if (operation.getResponses() != null) {
                    operation.getResponses().values().forEach(response -> {
                        Content responseContent = response.getContent();
                        normalizeContentToJson(responseContent);
                        normalizeContentSchemas(responseContent, visitedSchemas);
                    });
                }
            }
        }
    }

    private static void normalizeParameterSchema(Parameter parameter, Set<Schema<?>> visited) {
        if (parameter != null && parameter.getSchema() != null) {
            normalizeSchemaDefaults(parameter.getSchema(), visited);
        }
    }

    private static void normalizeContentSchemas(Content content, Set<Schema<?>> visited) {
        if (content == null) {
            return;
        }
        content.values().forEach(mediaType -> {
            if (mediaType != null && mediaType.getSchema() != null) {
                normalizeSchemaDefaults(mediaType.getSchema(), visited);
            }
        });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static void normalizeSchemaDefaults(Schema<?> schema, Set<Schema<?>> visited) {
        if (schema == null || !visited.add(schema)) {
            return;
        }
        Object defaultVal = schema.getDefault();
        if (defaultVal instanceof String rawDefault) {
            Object coerced = coerceDefaultValue(resolveSchemaType(schema), rawDefault);
            if (coerced != rawDefault) {
                ((Schema) schema).setDefault(coerced);
            }
        }
        if (schema.getProperties() != null) {
            for (Object prop : ((Map<?, ?>) schema.getProperties()).values()) {
                if (prop instanceof Schema<?> child) {
                    normalizeSchemaDefaults(child, visited);
                }
            }
        }
        if (schema.getItems() != null) {
            normalizeSchemaDefaults(schema.getItems(), visited);
        }
        if (schema.getAdditionalProperties() instanceof Schema<?> additionalSchema) {
            normalizeSchemaDefaults(additionalSchema, visited);
        }
        if (schema.getAllOf() != null) {
            schema.getAllOf().forEach(child -> normalizeSchemaDefaults(child, visited));
        }
        if (schema.getOneOf() != null) {
            schema.getOneOf().forEach(child -> normalizeSchemaDefaults(child, visited));
        }
        if (schema.getAnyOf() != null) {
            schema.getAnyOf().forEach(child -> normalizeSchemaDefaults(child, visited));
        }
    }

    private static String resolveSchemaType(Schema<?> schema) {
        if (schema.getType() != null && !schema.getType().isBlank()) {
            return schema.getType();
        }
        if (schema.getTypes() != null) {
            for (String type : schema.getTypes()) {
                if (type != null && !"null".equals(type)) {
                    return type;
                }
            }
        }
        return null;
    }

    static Object coerceDefaultValue(String schemaType, String rawDefault) {
        if (schemaType == null || rawDefault == null) {
            return rawDefault;
        }
        String trimmed = rawDefault.trim();
        if (trimmed.isEmpty()) {
            return rawDefault;
        }
        if ("integer".equals(schemaType)) {
            try {
                return Long.parseLong(trimmed);
            } catch (NumberFormatException ignored) {
                return rawDefault;
            }
        }
        if ("number".equals(schemaType)) {
            try {
                return Double.parseDouble(trimmed);
            } catch (NumberFormatException ignored) {
                return rawDefault;
            }
        }
        if ("boolean".equals(schemaType)) {
            if ("true".equalsIgnoreCase(trimmed)) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(trimmed)) {
                return Boolean.FALSE;
            }
        }
        return rawDefault;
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
