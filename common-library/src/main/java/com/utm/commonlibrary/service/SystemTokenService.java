package com.utm.commonlibrary.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

@Service
@Slf4j
public class SystemTokenService {

    public static final String DEFAULT_M2M_CLIENT_ID = "utm-internal-m2m";

    private final RestClient authRestClient;
    private final String tokenUrl;
    private final String clientId;
    private final String clientSecret;
    private final ReentrantLock tokenLock = new ReentrantLock();
    private final AtomicBoolean missingCredentialsWarned = new AtomicBoolean(false);

    private static final long FAILURE_BACKOFF_SECONDS = 5L;

    private volatile String cachedToken;
    private volatile Instant expiryTime = Instant.MIN;
    private volatile Instant nextRetryAfter = Instant.MIN;

    @Autowired
    public SystemTokenService(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:http://identity/realms/UTM}") String issuerUri,
            @Value("${utm.system-auth.token-url:}") String customTokenUrl,
            @Value("${utm.system-auth.client-id:${UTM_SYSTEM_AUTH_CLIENT_ID:utm-internal-m2m}}") String clientId,
            @Value("${utm.system-auth.client-secret:${UTM_SYSTEM_AUTH_CLIENT_SECRET:}}") String clientSecret
    ) {
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.authRestClient = RestClient.builder().requestFactory(factory).build();

        this.tokenUrl = (customTokenUrl != null && !customTokenUrl.isBlank())
                ? customTokenUrl
                : issuerUri + "/protocol/openid-connect/token";
        this.clientId = (clientId != null && !clientId.isBlank()) ? clientId.trim() : DEFAULT_M2M_CLIENT_ID;
        this.clientSecret = (clientSecret != null && !clientSecret.isBlank()) ? clientSecret.trim() : "";
    }

    public String getSystemToken() {
        Instant now = Instant.now();
        String token = cachedToken;
        if (token != null && now.isBefore(expiryTime.minusSeconds(30))) {
            return token;
        }
        if (now.isBefore(nextRetryAfter)) {
            return token != null && now.isBefore(expiryTime) ? token : null;
        }

        tokenLock.lock();
        try {
            now = Instant.now();
            if (cachedToken != null && now.isBefore(expiryTime.minusSeconds(30))) {
                return cachedToken;
            }
            if (now.isBefore(nextRetryAfter)) {
                return cachedToken != null && now.isBefore(expiryTime) ? cachedToken : null;
            }

            if (clientSecret.isBlank()) {
                if (missingCredentialsWarned.compareAndSet(false, true)) {
                    log.warn("SystemTokenService credentials not configured (set UTM_SYSTEM_AUTH_CLIENT_SECRET for client '{}')", clientId);
                } else {
                    log.debug("SystemTokenService credentials not configured");
                }
                return null;
            }

            MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
            formData.add("grant_type", "client_credentials");
            formData.add("client_id", clientId);
            formData.add("client_secret", clientSecret);

            TokenResponse response = authRestClient.post()
                    .uri(tokenUrl)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(formData)
                    .retrieve()
                    .body(TokenResponse.class);

            if (response != null && response.accessToken() != null) {
                this.cachedToken = response.accessToken();
                long expiresIn = response.expiresIn() != null ? response.expiresIn() : 300L;
                this.expiryTime = Instant.now().plusSeconds(expiresIn);
                this.nextRetryAfter = Instant.MIN;
                log.debug("Successfully obtained system auth token for client '{}', expires in {}s", clientId, expiresIn);
                return cachedToken;
            }
            this.nextRetryAfter = Instant.now().plusSeconds(FAILURE_BACKOFF_SECONDS);
        } catch (Exception ex) {
            this.nextRetryAfter = Instant.now().plusSeconds(FAILURE_BACKOFF_SECONDS);
            log.error("Failed to obtain system auth token from {}: {}", tokenUrl, ex.getMessage());
        } finally {
            tokenLock.unlock();
        }
        return cachedToken != null && Instant.now().isBefore(expiryTime) ? cachedToken : null;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TokenResponse(
            @JsonProperty("access_token") String accessToken,
            @JsonProperty("expires_in") Long expiresIn,
            @JsonProperty("token_type") String tokenType
    ) {}
}
