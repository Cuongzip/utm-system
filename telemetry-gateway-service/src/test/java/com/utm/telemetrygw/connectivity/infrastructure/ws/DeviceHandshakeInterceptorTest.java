package com.utm.telemetrygw.connectivity.infrastructure.ws;

import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.policy.CryptoDigestPolicy;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceCertificate;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ManufacturerApiKey;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceCertificateRepository;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.ManufacturerApiKeyRepository;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.WebSocketHandler;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: DeviceHandshakeInterceptor (/ws/devices X-API-Key & mTLS Enforcement)")
class DeviceHandshakeInterceptorTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-14T10:00:00Z");
    private static X509Certificate validClientCert;
    private static String validClientCertFingerprint;
    private static X509Certificate expiredClientCert;

    @Mock
    private ManufacturerApiKeyRepository apiKeyRepository;

    @Mock
    private DeviceCertificateRepository deviceCertificateRepository;

    @Mock
    private DeviceRegistrationRepository deviceRegistrationRepository;

    @Mock
    private WebSocketHandler wsHandler;

    private DeviceHandshakeInterceptor interceptor;

    @BeforeAll
    static void generateTestCertificates() throws Exception {
        KeyPairGenerator keyGen = KeyPairGenerator.getInstance("RSA");
        keyGen.initialize(2048, new SecureRandom());
        KeyPair keyPair = keyGen.generateKeyPair();

        validClientCert = buildSelfSignedCert(
                keyPair,
                "CN=DRONE-MTLS-01",
                Date.from(FIXED_NOW.minusSeconds(3600)),
                Date.from(FIXED_NOW.plusSeconds(86_400 * 30L)));
        validClientCertFingerprint = CryptoDigestPolicy.sha256HexUpper(validClientCert.getEncoded());

        expiredClientCert = buildSelfSignedCert(
                keyPair,
                "CN=DRONE-MTLS-EXPIRED",
                Date.from(FIXED_NOW.minusSeconds(86_400 * 10L)),
                Date.from(FIXED_NOW.minusSeconds(3600)));
    }

    @BeforeEach
    void setUp() {
        interceptor = new DeviceHandshakeInterceptor(
                apiKeyRepository,
                deviceCertificateRepository,
                deviceRegistrationRepository,
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Should accept /ws/devices upgrade when valid active X-API-Key is provided")
    void beforeHandshake_validApiKey_acceptsAndPopulatesAttributes() {
        String rawKey = "utm_live_valid_ws_handshake_key_001";
        String keyHash = CryptoDigestPolicy.sha256Hex(rawKey);
        ManufacturerApiKey activeKey = ManufacturerApiKey.builder()
                .id("key-ws-1")
                .name("DJI Bridge")
                .manufacturerName("DJI")
                .keyPrefix(rawKey.substring(0, 14))
                .keyHash(keyHash)
                .scopes(List.of("telemetry:write"))
                .isActive(true)
                .expiresAt(ZonedDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC).plusDays(30))
                .build();
        when(apiKeyRepository.findByKeyHash(keyHash)).thenReturn(Optional.of(activeKey));

        MockHttpServletRequest servletReq = new MockHttpServletRequest("GET", "/ws/devices");
        servletReq.addHeader(DeviceHandshakeInterceptor.HEADER_API_KEY, rawKey);
        MockHttpServletResponse servletResp = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(servletReq),
                new ServletServerHttpResponse(servletResp),
                wsHandler,
                attrs);

        assertThat(allowed).isTrue();
        assertThat(attrs)
                .containsEntry(DeviceHandshakeInterceptor.ATTR_AUTH_METHOD, "api_key")
                .containsEntry(DeviceHandshakeInterceptor.ATTR_API_KEY_ID, "key-ws-1")
                .containsEntry(DeviceHandshakeInterceptor.ATTR_MANUFACTURER, "DJI");
    }

    @Test
    @DisplayName("Should accept /ws/devices upgrade when valid mTLS X.509 client certificate matches active device")
    void beforeHandshake_validMtlsClientCert_acceptsAndPopulatesDeviceAttributes() {
        DeviceCertificate storedCert = DeviceCertificate.builder()
                .id("cert-ws-1")
                .deviceRegistrationId("dev-mtls-1")
                .fingerprint(validClientCertFingerprint)
                .expiresAt(ZonedDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC).plusDays(30))
                .build();
        DeviceRegistration activeDevice = DeviceRegistration.builder()
                .id("dev-mtls-1")
                .deviceIdentifier("DRONE-MTLS-01")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .build();

        when(deviceCertificateRepository.findByFingerprintIgnoreCaseAndRevokedAtIsNull(validClientCertFingerprint))
                .thenReturn(Optional.of(storedCert));
        when(deviceRegistrationRepository.findById("dev-mtls-1"))
                .thenReturn(Optional.of(activeDevice));

        MockHttpServletRequest servletReq = new MockHttpServletRequest("GET", "/ws/devices");
        servletReq.setAttribute(DeviceHandshakeInterceptor.JAKARTA_X509_ATTR, new X509Certificate[]{validClientCert});
        MockHttpServletResponse servletResp = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(servletReq),
                new ServletServerHttpResponse(servletResp),
                wsHandler,
                attrs);

        assertThat(allowed).isTrue();
        assertThat(attrs)
                .containsEntry(DeviceHandshakeInterceptor.ATTR_AUTH_METHOD, "mtls")
                .containsEntry(DeviceHandshakeInterceptor.ATTR_DEVICE_ID, "dev-mtls-1")
                .containsEntry(DeviceHandshakeInterceptor.ATTR_DEVICE_IDENTIFIER, "DRONE-MTLS-01")
                .containsEntry(DeviceHandshakeInterceptor.ATTR_CERT_FINGERPRINT, validClientCertFingerprint);
    }

    @Test
    @DisplayName("Should reject /ws/devices upgrade with 401 when neither X-API-Key nor X.509 client cert is provided")
    void beforeHandshake_missingCredentials_rejectsWithUnauthorized() {
        MockHttpServletRequest servletReq = new MockHttpServletRequest("GET", "/ws/devices");
        MockHttpServletResponse servletResp = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(servletReq),
                new ServletServerHttpResponse(servletResp),
                wsHandler,
                attrs);

        assertThat(allowed).isFalse();
        assertThat(servletResp.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(attrs).isEmpty();
    }

    @Test
    @DisplayName("Should reject /ws/devices upgrade with 401 when X-API-Key is unknown")
    void beforeHandshake_unknownApiKey_rejectsWithUnauthorized() {
        String rawKey = "utm_live_unknown_key_value_999";
        when(apiKeyRepository.findByKeyHash(CryptoDigestPolicy.sha256Hex(rawKey))).thenReturn(Optional.empty());

        MockHttpServletRequest servletReq = new MockHttpServletRequest("GET", "/ws/devices");
        servletReq.addHeader(DeviceHandshakeInterceptor.HEADER_API_KEY, rawKey);
        MockHttpServletResponse servletResp = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(servletReq),
                new ServletServerHttpResponse(servletResp),
                wsHandler,
                attrs);

        assertThat(allowed).isFalse();
        assertThat(servletResp.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
        assertThat(attrs).isEmpty();
    }

    @Test
    @DisplayName("Should reject /ws/devices upgrade with 401 when X-API-Key is revoked or expired")
    void beforeHandshake_revokedOrExpiredApiKey_rejectsWithUnauthorized() {
        String revokedRaw = "utm_live_revoked_key_value_001";
        ManufacturerApiKey revokedKey = ManufacturerApiKey.builder()
                .id("key-revoked")
                .keyHash(CryptoDigestPolicy.sha256Hex(revokedRaw))
                .isActive(false)
                .revokedAt(ZonedDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC).minusHours(1))
                .build();
        when(apiKeyRepository.findByKeyHash(revokedKey.getKeyHash())).thenReturn(Optional.of(revokedKey));

        MockHttpServletRequest revokedReq = new MockHttpServletRequest("GET", "/ws/devices");
        revokedReq.addHeader(DeviceHandshakeInterceptor.HEADER_API_KEY, revokedRaw);
        MockHttpServletResponse revokedResp = new MockHttpServletResponse();

        assertThat(interceptor.beforeHandshake(
                new ServletServerHttpRequest(revokedReq),
                new ServletServerHttpResponse(revokedResp),
                wsHandler,
                new HashMap<>())).isFalse();
        assertThat(revokedResp.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());

        String expiredRaw = "utm_live_expired_key_value_002";
        ManufacturerApiKey expiredKey = ManufacturerApiKey.builder()
                .id("key-expired")
                .keyHash(CryptoDigestPolicy.sha256Hex(expiredRaw))
                .isActive(true)
                .expiresAt(ZonedDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC).minusMinutes(5))
                .build();
        when(apiKeyRepository.findByKeyHash(expiredKey.getKeyHash())).thenReturn(Optional.of(expiredKey));

        MockHttpServletRequest expiredReq = new MockHttpServletRequest("GET", "/ws/devices");
        expiredReq.addHeader(DeviceHandshakeInterceptor.HEADER_API_KEY, expiredRaw);
        MockHttpServletResponse expiredResp = new MockHttpServletResponse();

        assertThat(interceptor.beforeHandshake(
                new ServletServerHttpRequest(expiredReq),
                new ServletServerHttpResponse(expiredResp),
                wsHandler,
                new HashMap<>())).isFalse();
        assertThat(expiredResp.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    @DisplayName("Should reject /ws/devices upgrade with 401 when mTLS client cert is expired or device registration is revoked")
    void beforeHandshake_expiredCertOrRevokedDevice_rejectsWithUnauthorized() {
        MockHttpServletRequest expiredCertReq = new MockHttpServletRequest("GET", "/ws/devices");
        expiredCertReq.setAttribute(
                DeviceHandshakeInterceptor.JAKARTA_X509_ATTR, new X509Certificate[]{expiredClientCert});
        MockHttpServletResponse expiredCertResp = new MockHttpServletResponse();

        assertThat(interceptor.beforeHandshake(
                new ServletServerHttpRequest(expiredCertReq),
                new ServletServerHttpResponse(expiredCertResp),
                wsHandler,
                new HashMap<>())).isFalse();
        assertThat(expiredCertResp.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());

        DeviceCertificate storedCert = DeviceCertificate.builder()
                .id("cert-revoked-dev")
                .deviceRegistrationId("dev-revoked")
                .fingerprint(validClientCertFingerprint)
                .expiresAt(ZonedDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC).plusDays(30))
                .build();
        DeviceRegistration revokedDevice = DeviceRegistration.builder()
                .id("dev-revoked")
                .deviceIdentifier("DRONE-REVOKED")
                .registrationStatus(DeviceRegistrationStatus.REVOKED)
                .build();
        when(deviceCertificateRepository.findByFingerprintIgnoreCaseAndRevokedAtIsNull(validClientCertFingerprint))
                .thenReturn(Optional.of(storedCert));
        when(deviceRegistrationRepository.findById("dev-revoked")).thenReturn(Optional.of(revokedDevice));

        MockHttpServletRequest revokedDevReq = new MockHttpServletRequest("GET", "/ws/devices");
        revokedDevReq.setAttribute(
                DeviceHandshakeInterceptor.JAKARTA_X509_ATTR, new X509Certificate[]{validClientCert});
        MockHttpServletResponse revokedDevResp = new MockHttpServletResponse();

        assertThat(interceptor.beforeHandshake(
                new ServletServerHttpRequest(revokedDevReq),
                new ServletServerHttpResponse(revokedDevResp),
                wsHandler,
                new HashMap<>())).isFalse();
        assertThat(revokedDevResp.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED.value());
    }

    @Test
    @DisplayName("Should reject /ws/devices upgrade with 403 when X-API-Key only has status:read scope")
    void beforeHandshake_apiKeyMissingTelemetryWriteScope_rejectsWithForbiddenWithoutMutatingState() {
        String rawKey = "utm_live_status_read_only_key_001";
        String keyHash = CryptoDigestPolicy.sha256Hex(rawKey);
        ManufacturerApiKey readOnlyKey = ManufacturerApiKey.builder()
                .id("key-read-only")
                .name("Read Only Bridge")
                .manufacturerName("DJI")
                .keyPrefix(rawKey.substring(0, 14))
                .keyHash(keyHash)
                .scopes(List.of("status:read"))
                .isActive(true)
                .expiresAt(ZonedDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC).plusDays(30))
                .build();
        when(apiKeyRepository.findByKeyHash(keyHash)).thenReturn(Optional.of(readOnlyKey));

        MockHttpServletRequest servletReq = new MockHttpServletRequest("GET", "/ws/devices");
        servletReq.addHeader(DeviceHandshakeInterceptor.HEADER_API_KEY, rawKey);
        MockHttpServletResponse servletResp = new MockHttpServletResponse();
        Map<String, Object> attrs = new HashMap<>();

        boolean allowed = interceptor.beforeHandshake(
                new ServletServerHttpRequest(servletReq),
                new ServletServerHttpResponse(servletResp),
                wsHandler,
                attrs);

        assertThat(allowed).isFalse();
        assertThat(servletResp.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(attrs).isEmpty();
        assertThat(readOnlyKey.getLastUsedAt()).isNull();
        verify(apiKeyRepository, never()).save(any(ManufacturerApiKey.class));
        verify(apiKeyRepository, never()).touchLastUsedAt(any(), any());
    }

    @Test
    @DisplayName("Should reject /ws/devices upgrade with 403 when X-API-Key has null or empty scopes")
    void beforeHandshake_apiKeyWithNullOrEmptyScopes_rejectsWithForbidden() {
        String nullScopesRaw = "utm_live_null_scopes_key_001";
        ManufacturerApiKey nullScopesKey = ManufacturerApiKey.builder()
                .id("key-null-scopes")
                .keyHash(CryptoDigestPolicy.sha256Hex(nullScopesRaw))
                .scopes(null)
                .isActive(true)
                .expiresAt(ZonedDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC).plusDays(30))
                .build();
        when(apiKeyRepository.findByKeyHash(nullScopesKey.getKeyHash())).thenReturn(Optional.of(nullScopesKey));

        MockHttpServletRequest nullScopesReq = new MockHttpServletRequest("GET", "/ws/devices");
        nullScopesReq.addHeader(DeviceHandshakeInterceptor.HEADER_API_KEY, nullScopesRaw);
        MockHttpServletResponse nullScopesResp = new MockHttpServletResponse();
        Map<String, Object> nullScopesAttrs = new HashMap<>();

        assertThat(interceptor.beforeHandshake(
                new ServletServerHttpRequest(nullScopesReq),
                new ServletServerHttpResponse(nullScopesResp),
                wsHandler,
                nullScopesAttrs)).isFalse();
        assertThat(nullScopesResp.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(nullScopesAttrs).isEmpty();
        assertThat(nullScopesKey.getLastUsedAt()).isNull();

        String emptyScopesRaw = "utm_live_empty_scopes_key_002";
        ManufacturerApiKey emptyScopesKey = ManufacturerApiKey.builder()
                .id("key-empty-scopes")
                .keyHash(CryptoDigestPolicy.sha256Hex(emptyScopesRaw))
                .scopes(List.of())
                .isActive(true)
                .expiresAt(ZonedDateTime.ofInstant(FIXED_NOW, ZoneOffset.UTC).plusDays(30))
                .build();
        when(apiKeyRepository.findByKeyHash(emptyScopesKey.getKeyHash())).thenReturn(Optional.of(emptyScopesKey));

        MockHttpServletRequest emptyScopesReq = new MockHttpServletRequest("GET", "/ws/devices");
        emptyScopesReq.addHeader(DeviceHandshakeInterceptor.HEADER_API_KEY, emptyScopesRaw);
        MockHttpServletResponse emptyScopesResp = new MockHttpServletResponse();
        Map<String, Object> emptyScopesAttrs = new HashMap<>();

        assertThat(interceptor.beforeHandshake(
                new ServletServerHttpRequest(emptyScopesReq),
                new ServletServerHttpResponse(emptyScopesResp),
                wsHandler,
                emptyScopesAttrs)).isFalse();
        assertThat(emptyScopesResp.getStatus()).isEqualTo(HttpStatus.FORBIDDEN.value());
        assertThat(emptyScopesAttrs).isEmpty();
        assertThat(emptyScopesKey.getLastUsedAt()).isNull();
        verify(apiKeyRepository, never()).save(any(ManufacturerApiKey.class));
        verify(apiKeyRepository, never()).touchLastUsedAt(any(), any());
    }

    private static X509Certificate buildSelfSignedCert(
            KeyPair keyPair, String subjectDn, Date notBefore, Date notAfter) throws Exception {
        X500Name dn = new X500Name(subjectDn);
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                dn, BigInteger.valueOf(System.nanoTime()), notBefore, notAfter, dn, keyPair.getPublic());
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate());
        return new JcaX509CertificateConverter().getCertificate(builder.build(signer));
    }
}
