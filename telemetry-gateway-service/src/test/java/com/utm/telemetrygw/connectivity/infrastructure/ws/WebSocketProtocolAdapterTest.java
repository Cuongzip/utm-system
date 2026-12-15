package com.utm.telemetrygw.connectivity.infrastructure.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceType;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.model.OutboundDroneCommand;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceCertificate;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceCertificateRepository;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: WebSocketProtocolAdapter (/ws/devices)")
class WebSocketProtocolAdapterTest {

    @Mock
    private DeviceRegistrationRepository deviceRegistrationRepository;

    @Mock
    private DeviceCertificateRepository deviceCertificateRepository;

    @Mock
    private ConnectivityDeviceEventPublisher deviceEventPublisher;

    private WebSocketProtocolAdapter adapter;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<NormalizedTelemetryMessage> telemetryReceived = new CopyOnWriteArrayList<>();
    private final List<NormalizedCommandAck> acksReceived = new CopyOnWriteArrayList<>();
    private DeviceRegistration device;

    @BeforeEach
    void setUp() {
        adapter = new WebSocketProtocolAdapter(
                deviceRegistrationRepository,
                deviceCertificateRepository,
                new MessageNormalizerService(new TelemetryProtocolNormalizer()),
                deviceEventPublisher,
                null);
        adapter.setTelemetryHandler(telemetryReceived::add);
        adapter.setAckHandler(acksReceived::add);

        device = DeviceRegistration.builder()
                .id("dev-ws-1")
                .deviceType(DeviceType.DRONE)
                .droneId("drn-ws-1")
                .deviceIdentifier("WS-DRONE-1")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .connectionStatus(DeviceConnectionStatus.OFFLINE)
                .build();

        lenient().when(deviceRegistrationRepository.save(any(DeviceRegistration.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        lenient().when(deviceRegistrationRepository.findById("dev-ws-1"))
                .thenReturn(Optional.of(device));
    }

    @Test
    @DisplayName("Should authenticate by deviceIdentifier, forward telemetry, push commands/rates, correlate ACKs, and mark offline on disconnect")
    void fullWebSocketDeviceLifecycle_worksEndToEnd() throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("ws-sess-1");
        when(session.isOpen()).thenReturn(true);
        when(deviceRegistrationRepository.findByDeviceIdentifierIgnoreCaseAndRegistrationStatusNot(
                "WS-DRONE-1", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(device));

        adapter.afterConnectionEstablished(session);
        adapter.handleTextMessage(session, new TextMessage("""
                {"type":"device_connect","payload":{"authMethod":"token","deviceIdentifier":"WS-DRONE-1"}}
                """));

        assertThat(adapter.isDeviceConnected("dev-ws-1")).isTrue();
        assertThat(device.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
        assertThat(device.getSocketId()).isEqualTo("ws-sess-1");

        adapter.handleTextMessage(session, new TextMessage("""
                {"type":"device_telemetry","payload":{"latitude":10.7769,"longitude":106.7009,"altitude":45.0,"speed":10.5,"heading":120.0,"batteryPercentage":91.0,"flightMode":"GUIDED"}}
                """));
        assertThat(telemetryReceived).hasSize(1);
        assertThat(telemetryReceived.getFirst().protocol()).isEqualTo("websocket");
        assertThat(telemetryReceived.getFirst().flightMode()).isEqualTo("GUIDED");

        boolean sent = adapter.sendCommand("dev-ws-1", new OutboundDroneCommand(
                "cmd-ws-1", "drn-ws-1", "flt-1", "goto", "{\"latitude\":10.78,\"longitude\":106.71}", 2, 2000));
        assertThat(sent).isTrue();
        adapter.pushTelemetryRate("dev-ws-1", 10.0, 100L);

        ArgumentCaptor<TextMessage> outboundCaptor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session, atLeastOnce()).sendMessage(outboundCaptor.capture());
        List<JsonNode> sentMessages = new java.util.ArrayList<>();
        for (TextMessage tm : outboundCaptor.getAllValues()) {
            sentMessages.add(objectMapper.readTree(tm.getPayload()));
        }
        assertThat(sentMessages).anyMatch(n -> "device_connected".equals(n.path("type").asText()) && n.path("success").asBoolean());
        assertThat(sentMessages).anyMatch(n -> "device_command".equals(n.path("type").asText())
                && "cmd-ws-1".equals(n.path("payload").path("commandId").asText()));
        assertThat(sentMessages).anyMatch(n -> "telemetry_rate_change".equals(n.path("type").asText())
                && n.path("payload").path("rateHz").asDouble() == 10.0);

        adapter.handleTextMessage(session, new TextMessage("""
                {"type":"device_command_ack","payload":{"commandId":"cmd-ws-1","status":"completed","message":"Target reached"}}
                """));
        assertThat(acksReceived).hasSize(1);
        assertThat(acksReceived.getFirst().status()).isEqualTo("COMPLETED");

        adapter.handleTextMessage(session, new TextMessage("""
                {"type":"device_heartbeat"}
                """));

        adapter.afterConnectionClosed(session, CloseStatus.NORMAL);
        assertThat(adapter.isDeviceConnected("dev-ws-1")).isFalse();
        assertThat(device.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.OFFLINE);
        assertThat(device.getSocketId()).isNull();
        verify(deviceEventPublisher, times(1)).publishDeviceConnected(device);
        verify(deviceEventPublisher, times(1)).publishDeviceDisconnected(device);
    }

    @Test
    @DisplayName("Should emit connected once on OFFLINE->ONLINE, skip re-emission while ONLINE, and emit disconnected once on ONLINE->OFFLINE")
    void connectionTransitions_emitOutboxEventsOnlyOnActualStateChanges() throws Exception {
        WebSocketSession session1 = mock(WebSocketSession.class);
        when(session1.getId()).thenReturn("ws-sess-a");
        when(session1.isOpen()).thenReturn(true);
        WebSocketSession session2 = mock(WebSocketSession.class);
        when(session2.getId()).thenReturn("ws-sess-b");
        when(session2.isOpen()).thenReturn(true);
        when(deviceRegistrationRepository.findByDeviceIdentifierIgnoreCaseAndRegistrationStatusNot(
                "WS-DRONE-1", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(device));

        adapter.handleTextMessage(session1, new TextMessage("""
                {"type":"device_connect","payload":{"authMethod":"token","deviceIdentifier":"WS-DRONE-1"}}
                """));
        verify(deviceEventPublisher, times(1)).publishDeviceConnected(device);

        adapter.handleTextMessage(session1, new TextMessage("""
                {"type":"device_heartbeat"}
                """));
        adapter.handleTextMessage(session2, new TextMessage("""
                {"type":"device_connect","payload":{"authMethod":"token","deviceIdentifier":"WS-DRONE-1"}}
                """));
        verify(deviceEventPublisher, times(1)).publishDeviceConnected(device);

        adapter.afterConnectionClosed(session2, CloseStatus.NORMAL);
        verify(deviceEventPublisher, times(1)).publishDeviceDisconnected(device);

        adapter.afterConnectionClosed(session2, CloseStatus.NORMAL);
        verify(deviceEventPublisher, times(1)).publishDeviceDisconnected(device);
    }

    @Test
    @DisplayName("Should authenticate device_connect using active X.509 certificate fingerprint")
    void deviceConnect_byCertificateFingerprint_authenticatesDevice() throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("ws-sess-cert");
        when(session.isOpen()).thenReturn(true);

        DeviceCertificate cert = DeviceCertificate.builder()
                .id("cert-1")
                .deviceRegistrationId("dev-ws-1")
                .fingerprint("ABCDEF1234")
                .expiresAt(ZonedDateTime.now().plusDays(30))
                .build();
        when(deviceCertificateRepository.findByFingerprintIgnoreCaseAndRevokedAtIsNull("ABCDEF1234"))
                .thenReturn(Optional.of(cert));

        adapter.handleTextMessage(session, new TextMessage("""
                {"type":"device_connect","payload":{"authMethod":"certificate","certificateFingerprint":"ABCDEF1234"}}
                """));

        assertThat(adapter.isDeviceConnected("dev-ws-1")).isTrue();
    }

    @Test
    @DisplayName("Should bind session for mTLS connection when payload deviceIdentifier matches authenticated device ID")
    void deviceConnect_mtlsMatchingIdentifier_bindsSessionAndReturnsSuccess() throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("ws-sess-mtls-match");
        when(session.isOpen()).thenReturn(true);
        when(session.getAttributes()).thenReturn(Map.of(
                DeviceHandshakeInterceptor.ATTR_AUTH_METHOD, "mtls",
                DeviceHandshakeInterceptor.ATTR_DEVICE_ID, "dev-ws-1"));
        when(deviceRegistrationRepository.findByDeviceIdentifierIgnoreCaseAndRegistrationStatusNot(
                "WS-DRONE-1", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(device));

        adapter.handleTextMessage(session, new TextMessage("""
                {"type":"device_connect","payload":{"deviceIdentifier":"WS-DRONE-1"}}
                """));

        assertThat(adapter.isDeviceConnected("dev-ws-1")).isTrue();
        assertThat(device.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
        assertThat(device.getSocketId()).isEqualTo("ws-sess-mtls-match");
        verify(deviceEventPublisher, times(1)).publishDeviceConnected(device);

        ArgumentCaptor<TextMessage> outboundCaptor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session).sendMessage(outboundCaptor.capture());
        JsonNode response = objectMapper.readTree(outboundCaptor.getValue().getPayload());
        assertThat(response.path("type").asText()).isEqualTo("device_connected");
        assertThat(response.path("success").asBoolean()).isTrue();
        assertThat(response.path("deviceId").asText()).isEqualTo("dev-ws-1");
        assertThat(response.path("deviceIdentifier").asText()).isEqualTo("WS-DRONE-1");
        assertThat(response.path("droneId").asText()).isEqualTo("drn-ws-1");
    }

    @Test
    @DisplayName("Should bind session directly by authenticated device ID when mTLS payload omits identifier and fingerprint")
    void deviceConnect_mtlsOmittedPayloadIdentifiers_bindsDirectlyByAuthenticatedDeviceId() throws Exception {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn("ws-sess-mtls-direct");
        when(session.isOpen()).thenReturn(true);
        when(session.getAttributes()).thenReturn(Map.of(
                DeviceHandshakeInterceptor.ATTR_AUTH_METHOD, "mtls",
                DeviceHandshakeInterceptor.ATTR_DEVICE_ID, "dev-ws-1"));

        adapter.handleTextMessage(session, new TextMessage("""
                {"type":"device_connect","payload":{}}
                """));

        assertThat(adapter.isDeviceConnected("dev-ws-1")).isTrue();
        assertThat(device.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
        assertThat(device.getSocketId()).isEqualTo("ws-sess-mtls-direct");
        verify(deviceEventPublisher, times(1)).publishDeviceConnected(device);

        ArgumentCaptor<TextMessage> outboundCaptor = ArgumentCaptor.forClass(TextMessage.class);
        verify(session).sendMessage(outboundCaptor.capture());
        JsonNode response = objectMapper.readTree(outboundCaptor.getValue().getPayload());
        assertThat(response.path("type").asText()).isEqualTo("device_connected");
        assertThat(response.path("success").asBoolean()).isTrue();
        assertThat(response.path("deviceId").asText()).isEqualTo("dev-ws-1");
        assertThat(response.path("deviceIdentifier").asText()).isEqualTo("WS-DRONE-1");
    }

    @Test
    @DisplayName("Should reject mTLS device_connect without binding when payload spoofs another device identifier or fingerprint")
    void deviceConnect_mtlsSpoofedDeviceIdentity_rejectsWithoutBindingSession() throws Exception {
        DeviceRegistration otherDevice = DeviceRegistration.builder()
                .id("dev-ws-2")
                .deviceType(DeviceType.DRONE)
                .droneId("drn-ws-2")
                .deviceIdentifier("WS-DRONE-2")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .connectionStatus(DeviceConnectionStatus.OFFLINE)
                .build();
        DeviceCertificate otherCert = DeviceCertificate.builder()
                .id("cert-other")
                .deviceRegistrationId("dev-ws-2")
                .fingerprint("SPOOFED-FINGERPRINT-2")
                .expiresAt(ZonedDateTime.now().plusDays(30))
                .build();
        when(deviceRegistrationRepository.findByDeviceIdentifierIgnoreCaseAndRegistrationStatusNot(
                "WS-DRONE-2", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(otherDevice));
        when(deviceCertificateRepository.findByFingerprintIgnoreCaseAndRevokedAtIsNull("SPOOFED-FINGERPRINT-2"))
                .thenReturn(Optional.of(otherCert));
        when(deviceRegistrationRepository.findById("dev-ws-2")).thenReturn(Optional.of(otherDevice));

        WebSocketSession spoofedIdSession = mock(WebSocketSession.class);
        when(spoofedIdSession.isOpen()).thenReturn(true);
        when(spoofedIdSession.getAttributes()).thenReturn(Map.of(
                DeviceHandshakeInterceptor.ATTR_AUTH_METHOD, "mtls",
                DeviceHandshakeInterceptor.ATTR_DEVICE_ID, "dev-ws-1"));

        adapter.handleTextMessage(spoofedIdSession, new TextMessage("""
                {"type":"device_connect","payload":{"deviceIdentifier":"WS-DRONE-2"}}
                """));

        WebSocketSession spoofedCertSession = mock(WebSocketSession.class);
        when(spoofedCertSession.isOpen()).thenReturn(true);
        when(spoofedCertSession.getAttributes()).thenReturn(Map.of(
                DeviceHandshakeInterceptor.ATTR_AUTH_METHOD, "mtls",
                DeviceHandshakeInterceptor.ATTR_DEVICE_ID, "dev-ws-1"));

        adapter.handleTextMessage(spoofedCertSession, new TextMessage("""
                {"type":"device_connect","payload":{"deviceIdentifier":"WS-DRONE-1","certificateFingerprint":"SPOOFED-FINGERPRINT-2"}}
                """));

        WebSocketSession missingIdSession = mock(WebSocketSession.class);
        when(missingIdSession.isOpen()).thenReturn(true);
        Map<String, Object> missingIdAttrs = new HashMap<>();
        missingIdAttrs.put(DeviceHandshakeInterceptor.ATTR_AUTH_METHOD, "mtls");
        when(missingIdSession.getAttributes()).thenReturn(missingIdAttrs);

        adapter.handleTextMessage(missingIdSession, new TextMessage("""
                {"type":"device_connect","payload":{"deviceIdentifier":"WS-DRONE-1"}}
                """));

        assertThat(adapter.isDeviceConnected("dev-ws-1")).isFalse();
        assertThat(adapter.isDeviceConnected("dev-ws-2")).isFalse();
        verify(deviceRegistrationRepository, never()).save(any(DeviceRegistration.class));
        verify(deviceEventPublisher, never()).publishDeviceConnected(any(DeviceRegistration.class));

        for (WebSocketSession rejectedSession : List.of(spoofedIdSession, spoofedCertSession, missingIdSession)) {
            ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
            verify(rejectedSession).sendMessage(captor.capture());
            JsonNode response = objectMapper.readTree(captor.getValue().getPayload());
            assertThat(response.path("type").asText()).isEqualTo("device_connected");
            assertThat(response.path("success").asBoolean()).isFalse();
            assertThat(response.path("error").asText()).isNotBlank();
        }
    }
}
