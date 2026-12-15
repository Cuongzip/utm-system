package com.utm.telemetrygw.connectivity.infrastructure.ws;

import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.policy.CryptoDigestPolicy;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceCertificate;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ManufacturerApiKey;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceCertificateRepository;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.ManufacturerApiKeyRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.Map;
import java.util.Optional;

@Component
@Slf4j
public class DeviceHandshakeInterceptor implements HandshakeInterceptor {

    public static final String HEADER_API_KEY = "X-API-Key";
    public static final String JAKARTA_X509_ATTR = "jakarta.servlet.request.X509Certificate";
    public static final String JAVAX_X509_ATTR = "javax.servlet.request.X509Certificate";
    public static final String REQUIRED_API_KEY_SCOPE = "telemetry:write";
    public static final String ATTR_AUTH_METHOD = "wsAuthMethod";
    public static final String ATTR_API_KEY_ID = "wsApiKeyId";
    public static final String ATTR_MANUFACTURER = "wsManufacturer";
    public static final String ATTR_DEVICE_ID = "wsDeviceId";
    public static final String ATTR_DEVICE_IDENTIFIER = "wsDeviceIdentifier";
    public static final String ATTR_CERT_FINGERPRINT = "wsCertificateFingerprint";

    private final ManufacturerApiKeyRepository apiKeyRepository;
    private final DeviceCertificateRepository deviceCertificateRepository;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final Clock clock;

    public DeviceHandshakeInterceptor(
            ManufacturerApiKeyRepository apiKeyRepository,
            DeviceCertificateRepository deviceCertificateRepository,
            DeviceRegistrationRepository deviceRegistrationRepository,
            Clock clock) {
        this.apiKeyRepository = apiKeyRepository;
        this.deviceCertificateRepository = deviceCertificateRepository;
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes) {
        ZonedDateTime now = ZonedDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

        if (authenticateMtlsClientCertificate(request, attributes, now)) {
            return true;
        }
        ApiKeyAuthResult apiKeyResult = authenticateApiKey(request, attributes, now);
        if (apiKeyResult == ApiKeyAuthResult.AUTHENTICATED) {
            return true;
        }
        if (apiKeyResult == ApiKeyAuthResult.FORBIDDEN) {
            log.warn("Rejected /ws/devices WebSocket upgrade from {}: API key missing {} scope",
                    request.getRemoteAddress(), REQUIRED_API_KEY_SCOPE);
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }

        log.warn("Rejected unauthenticated /ws/devices WebSocket upgrade from {}", request.getRemoteAddress());
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        return false;
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception) {
    }

    private boolean authenticateMtlsClientCertificate(
            ServerHttpRequest request,
            Map<String, Object> attributes,
            ZonedDateTime now) {
        X509Certificate clientCert = extractClientCertificate(request);
        if (clientCert == null) {
            return false;
        }
        try {
            clientCert.checkValidity(Date.from(now.toInstant()));
            String fingerprint = CryptoDigestPolicy.sha256HexUpper(clientCert.getEncoded());
            Optional<DeviceCertificate> certOpt = deviceCertificateRepository
                    .findByFingerprintIgnoreCaseAndRevokedAtIsNull(fingerprint);
            if (certOpt.isEmpty()) {
                log.warn("Rejected /ws/devices mTLS handshake: certificate fingerprint not active");
                return false;
            }
            DeviceCertificate cert = certOpt.get();
            if (cert.getExpiresAt() != null && now.isAfter(cert.getExpiresAt())) {
                log.warn("Rejected /ws/devices mTLS handshake: certificate {} expired", cert.getId());
                return false;
            }
            Optional<DeviceRegistration> regOpt = deviceRegistrationRepository.findById(cert.getDeviceRegistrationId())
                    .filter(reg -> reg.getRegistrationStatus() == DeviceRegistrationStatus.ACTIVE);
            if (regOpt.isEmpty()) {
                log.warn("Rejected /ws/devices mTLS handshake: device registration {} not active",
                        cert.getDeviceRegistrationId());
                return false;
            }
            DeviceRegistration reg = regOpt.get();
            attributes.put(ATTR_AUTH_METHOD, "mtls");
            attributes.put(ATTR_DEVICE_ID, reg.getId());
            attributes.put(ATTR_DEVICE_IDENTIFIER, reg.getDeviceIdentifier());
            attributes.put(ATTR_CERT_FINGERPRINT, fingerprint);
            return true;
        } catch (Exception ex) {
            log.warn("Rejected /ws/devices mTLS handshake: {}", ex.getMessage());
            return false;
        }
    }

    private ApiKeyAuthResult authenticateApiKey(
            ServerHttpRequest request,
            Map<String, Object> attributes,
            ZonedDateTime now) {
        String rawApiKey = request.getHeaders().getFirst(HEADER_API_KEY);
        if (rawApiKey == null || rawApiKey.isBlank()) {
            return ApiKeyAuthResult.UNAUTHENTICATED;
        }
        String keyHash = CryptoDigestPolicy.sha256Hex(rawApiKey.trim());
        Optional<ManufacturerApiKey> keyOpt = apiKeyRepository.findByKeyHash(keyHash);
        if (keyOpt.isEmpty()) {
            return ApiKeyAuthResult.UNAUTHENTICATED;
        }
        ManufacturerApiKey key = keyOpt.get();
        if (!key.isActive() || key.getRevokedAt() != null
                || (key.getExpiresAt() != null && now.isAfter(key.getExpiresAt()))) {
            return ApiKeyAuthResult.UNAUTHENTICATED;
        }
        if (key.getScopes() == null || !key.getScopes().contains(REQUIRED_API_KEY_SCOPE)) {
            return ApiKeyAuthResult.FORBIDDEN;
        }
        attributes.put(ATTR_AUTH_METHOD, "api_key");
        if (key.getId() != null) {
            attributes.put(ATTR_API_KEY_ID, key.getId());
        }
        if (key.getManufacturerName() != null) {
            attributes.put(ATTR_MANUFACTURER, key.getManufacturerName());
        }
        return ApiKeyAuthResult.AUTHENTICATED;
    }

    private enum ApiKeyAuthResult {
        AUTHENTICATED,
        FORBIDDEN,
        UNAUTHENTICATED
    }

    private static X509Certificate extractClientCertificate(ServerHttpRequest request) {
        if (!(request instanceof ServletServerHttpRequest servletRequest)) {
            return null;
        }
        HttpServletRequest httpReq = servletRequest.getServletRequest();
        Object attr = httpReq.getAttribute(JAKARTA_X509_ATTR);
        if (attr == null) {
            attr = httpReq.getAttribute(JAVAX_X509_ATTR);
        }
        if (attr instanceof X509Certificate[] certs && certs.length > 0) {
            return certs[0];
        }
        return null;
    }
}
