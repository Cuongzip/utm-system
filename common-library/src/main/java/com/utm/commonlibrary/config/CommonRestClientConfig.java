package com.utm.commonlibrary.config;

import com.utm.commonlibrary.service.SystemTokenService;
import com.utm.commonlibrary.utils.LocaleUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.RestClient;

import lombok.extern.slf4j.Slf4j;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.concurrent.Executors;

@Configuration
@Slf4j
public class CommonRestClientConfig {

    @Bean
    @ConditionalOnMissingBean(RestClient.class)
    public RestClient restClient(
            ObjectProvider<SystemTokenService> systemTokenServiceProvider,
            @Value("${utm.client.connect-timeout-ms:5000}") int connectTimeoutMs,
            @Value("${utm.client.read-timeout-ms:10000}") int readTimeoutMs) {
        // Use JDK HttpClient (HTTP/1.1 pooled NIO) instead of HttpURLConnection to avoid
        // the 5-connection/host limit and JDK 21 virtual-thread carrier pinning.
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        return RestClient.builder()
                .requestFactory(factory)
                .requestInterceptor((request, body, execution) -> {
                    if (request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION) == null) {
                        var authentication = SecurityContextHolder.getContext().getAuthentication();
                        if (authentication instanceof JwtAuthenticationToken jwtAuth) {
                            request.getHeaders().setBearerAuth(jwtAuth.getToken().getTokenValue());
                        } else {
                            SystemTokenService systemTokenService = systemTokenServiceProvider.getIfAvailable();
                            if (systemTokenService != null) {
                                String systemToken = systemTokenService.getSystemToken();
                                if (systemToken != null && !systemToken.isBlank()) {
                                    request.getHeaders().setBearerAuth(systemToken);
                                } else {
                                    log.warn("SystemTokenService returned null/empty token for request {}",
                                            request.getURI());
                                }
                            } else {
                                log.warn("No authentication and systemTokenService is NULL for request {}",
                                        request.getURI());
                            }
                        }
                    }
                    if (request.getHeaders().getFirst(HttpHeaders.ACCEPT_LANGUAGE) == null) {
                        request.getHeaders().set(HttpHeaders.ACCEPT_LANGUAGE, LocaleUtils.currentLanguageTag());
                    }
                    return execution.execute(request, body);
                })
                .build();
    }
}
