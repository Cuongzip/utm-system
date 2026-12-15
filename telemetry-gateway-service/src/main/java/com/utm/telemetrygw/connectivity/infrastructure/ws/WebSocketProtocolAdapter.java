package com.utm.telemetrygw.connectivity.infrastructure.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.application.port.ProtocolAdapter;
import com.utm.telemetrygw.connectivity.domain.model.ConnectedAdapterSession;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.model.OutboundDroneCommand;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceCertificateRepository;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.connectivity.infrastructure.ws.WsDeviceSessionManager.WsDeviceSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

@Component
@Slf4j
public class WebSocketProtocolAdapter extends TextWebSocketHandler implements ProtocolAdapter {

    private final MessageNormalizerService normalizerService;
    private final WsDeviceSessionManager sessionManager;
    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;
    private final AtomicLong messagesRoutedCount = new AtomicLong();

    private volatile Consumer<NormalizedTelemetryMessage> telemetryHandler;
    private volatile Consumer<NormalizedCommandAck> ackHandler;

    public WebSocketProtocolAdapter(
            DeviceRegistrationRepository deviceRegistrationRepository,
            DeviceCertificateRepository deviceCertificateRepository,
            MessageNormalizerService normalizerService,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate) {
        this.normalizerService = normalizerService;
        this.sessionManager = new WsDeviceSessionManager(
                deviceRegistrationRepository,
                deviceCertificateRepository,
                deviceEventPublisher,
                transactionTemplate);
    }

    @Override
    public String getProtocolName() {
        return "websocket";
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public boolean isDeviceConnected(String deviceId) {
        return sessionManager.isDeviceConnected(deviceId);
    }

    @Override
    public void disconnectDevice(String deviceId) {
        sessionManager.disconnectDevice(deviceId);
    }

    @Override
    public Collection<ConnectedAdapterSession> getConnectedSessions() {
        return sessionManager.getConnectedSessions();
    }

    @Override
    public long getMessagesRoutedCount() {
        return messagesRoutedCount.get();
    }

    @Override
    public void setTelemetryHandler(Consumer<NormalizedTelemetryMessage> telemetryHandler) {
        this.telemetryHandler = telemetryHandler;
    }

    @Override
    public void setAckHandler(Consumer<NormalizedCommandAck> ackHandler) {
        this.ackHandler = ackHandler;
    }

    @Override
    public boolean sendCommand(String deviceId, OutboundDroneCommand command) {
        WsDeviceSession ws = sessionManager.getByDeviceId(deviceId);
        if (ws == null || !ws.session.isOpen()) {
            return false;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("commandId", command.commandId());
        payload.put("commandType", command.commandType());
        payload.put("droneId", command.droneId());
        payload.put("flightId", command.flightId());
        payload.put("priority", command.priority());
        payload.put("timeoutMs", command.timeoutMs());
        if (command.parametersJson() != null && !command.parametersJson().isBlank()) {
            try {
                payload.put("parameters", objectMapper.readTree(command.parametersJson()));
            } catch (Exception ignored) {
                payload.put("parameters", command.parametersJson());
            }
        }
        boolean sent = sessionManager.sendJson(ws, Map.of("type", "device_command", "payload", payload));
        if (sent) {
            messagesRoutedCount.incrementAndGet();
        }
        return sent;
    }

    @Override
    public void pushTelemetryRate(String deviceId, double rateHz, long intervalMs) {
        WsDeviceSession ws = sessionManager.getByDeviceId(deviceId);
        if (ws == null || !ws.session.isOpen()) {
            return;
        }
        sessionManager.sendJson(ws, Map.of(
                "type", "telemetry_rate_change",
                "payload", Map.of("rateHz", rateHz, "intervalMs", intervalMs)));
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        log.debug("WebSocket device socket opened: {}", session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        JsonNode root;
        try {
            root = objectMapper.readTree(message.getPayload());
        } catch (Exception ex) {
            sessionManager.sendDirectJson(session, Map.of("type", "error", "error", "Invalid JSON payload"));
            return;
        }

        String msgType = textOrNull(root, "type");
        if (msgType == null || msgType.isBlank()) {
            sessionManager.sendDirectJson(session, Map.of("type", "error", "error", "Missing message type"));
            return;
        }
        JsonNode payload = root.has("payload") && root.get("payload").isObject() ? root.get("payload") : root;

        switch (msgType.trim().toLowerCase(Locale.ROOT)) {
            case "device_connect" -> handleDeviceConnect(session, payload);
            case "device_telemetry" -> handleDeviceTelemetry(session, payload);
            case "device_command_ack" -> handleDeviceCommandAck(session, payload);
            case "device_heartbeat" -> handleDeviceHeartbeat(session);
            default -> sessionManager.sendDirectJson(session,
                    Map.of("type", "error", "error", "Unsupported message type: " + msgType));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessionManager.handleSessionClosed(session);
    }

    private void handleDeviceConnect(WebSocketSession session, JsonNode data) {
        String authMethod = textOrNull(data, "authMethod");
        String certFingerprint = textOrNull(data, "certificateFingerprint");
        String deviceIdentifier = textOrNull(data, "deviceIdentifier");

        Map<String, Object> attrs = session.getAttributes();
        Optional<DeviceRegistration> regOpt;
        if (attrs != null && "mtls".equals(attrs.get(DeviceHandshakeInterceptor.ATTR_AUTH_METHOD))) {
            regOpt = resolveMtlsRegistration(session, attrs, certFingerprint, deviceIdentifier);
            if (regOpt.isEmpty()) {
                return;
            }
        } else if ("certificate".equalsIgnoreCase(authMethod) && certFingerprint != null && !certFingerprint.isBlank()) {
            regOpt = sessionManager.authenticateByCertificate(certFingerprint.trim());
            if (regOpt.isEmpty()) {
                sendDeviceConnectError(session, "Device not registered or certificate invalid");
                return;
            }
        } else if (deviceIdentifier != null && !deviceIdentifier.isBlank()) {
            regOpt = sessionManager.authenticateByIdentifier(deviceIdentifier.trim());
            if (regOpt.isEmpty()) {
                sendDeviceConnectError(session, "Device not registered or certificate invalid");
                return;
            }
        } else {
            sendDeviceConnectError(session, "Provide certificateFingerprint or deviceIdentifier");
            return;
        }

        DeviceRegistration reg = regOpt.get();
        if (reg.getRegistrationStatus() != DeviceRegistrationStatus.ACTIVE) {
            sendDeviceConnectError(session, "Device registration is not active");
            return;
        }

        WsDeviceSession wsSession = sessionManager.bindSession(session, reg);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("type", "device_connected");
        response.put("success", true);
        response.put("deviceId", reg.getId());
        response.put("deviceIdentifier", reg.getDeviceIdentifier());
        response.put("droneId", reg.getDroneId());
        sessionManager.sendJson(wsSession, response);
        log.info("WebSocket device authenticated: {} (session={})", reg.getDeviceIdentifier(), session.getId());
    }

    private Optional<DeviceRegistration> resolveMtlsRegistration(
            WebSocketSession session, Map<String, Object> attrs, String certFingerprint, String deviceIdentifier) {
        Object rawDeviceId = attrs.get(DeviceHandshakeInterceptor.ATTR_DEVICE_ID);
        String authenticatedDeviceId = rawDeviceId instanceof String s && !s.isBlank() ? s.trim() : null;
        if (authenticatedDeviceId == null) {
            sendDeviceConnectError(session, "Authenticated mTLS device identity is missing");
            return Optional.empty();
        }
        boolean hasCert = certFingerprint != null && !certFingerprint.isBlank();
        boolean hasIdentifier = deviceIdentifier != null && !deviceIdentifier.isBlank();
        if (!hasCert && !hasIdentifier) {
            return verifyMtlsCandidate(session, authenticatedDeviceId, sessionManager.findById(authenticatedDeviceId));
        }
        Optional<DeviceRegistration> matched = Optional.empty();
        if (hasCert) {
            matched = verifyMtlsCandidate(session, authenticatedDeviceId,
                    sessionManager.authenticateByCertificate(certFingerprint.trim()));
            if (matched.isEmpty()) {
                return Optional.empty();
            }
        }
        if (hasIdentifier) {
            matched = verifyMtlsCandidate(session, authenticatedDeviceId,
                    sessionManager.authenticateByIdentifier(deviceIdentifier.trim()));
        }
        return matched;
    }

    private Optional<DeviceRegistration> verifyMtlsCandidate(
            WebSocketSession session, String authenticatedDeviceId, Optional<DeviceRegistration> candidate) {
        if (candidate.isEmpty()) {
            sendDeviceConnectError(session, "Device not registered or certificate invalid");
            return Optional.empty();
        }
        if (!authenticatedDeviceId.equals(candidate.get().getId())) {
            sendDeviceConnectError(session, "Device identity does not match mTLS client certificate");
            return Optional.empty();
        }
        return candidate;
    }

    private void sendDeviceConnectError(WebSocketSession session, String error) {
        sessionManager.sendDirectJson(session, Map.of(
                "type", "device_connected",
                "success", false,
                "error", error));
    }

    private void handleDeviceTelemetry(WebSocketSession session, JsonNode payload) {
        WsDeviceSession ws = sessionManager.findBySession(session);
        if (ws == null) {
            sessionManager.sendDirectJson(session, Map.of("type", "error", "error", "Device not authenticated"));
            return;
        }
        if (ws.droneId == null || ws.droneId.isBlank()) {
            return;
        }
        ws.lastSeenAt = ZonedDateTime.now(ZoneOffset.UTC);

        NormalizedTelemetryMessage normalized = new NormalizedTelemetryMessage(
                ws.deviceId,
                ws.deviceIdentifier,
                ws.droneId,
                getProtocolName(),
                extractDouble(payload, "latitude", "lat"),
                extractDouble(payload, "longitude", "lon", "lng"),
                extractDouble(payload, "altitude", "alt"),
                extractDouble(payload, "altitudeAgl", "relativeAltitude"),
                extractDouble(payload, "speed", "groundspeed"),
                extractDouble(payload, "verticalSpeed", "climb"),
                extractDouble(payload, "heading", "hdg"),
                extractDouble(payload, "pitch"),
                extractDouble(payload, "roll"),
                extractDouble(payload, "yaw"),
                extractDouble(payload, "batteryPercentage", "batteryLevel"),
                extractDouble(payload, "batteryVoltage"),
                extractDouble(payload, "batteryTemperature"),
                null,
                extractDouble(payload, "signalStrength"),
                extractDouble(payload, "gpsHdop"),
                extractInt(payload, "gpsSatellites", "satellites"),
                textOrNull(payload, "flightMode"),
                textOrNull(payload, "systemStatus"),
                payload.has("armed") && payload.get("armed").isBoolean() ? payload.get("armed").asBoolean() : null,
                null,
                null,
                ZonedDateTime.now(ZoneOffset.UTC));

        messagesRoutedCount.incrementAndGet();
        Consumer<NormalizedTelemetryMessage> handler = this.telemetryHandler;
        if (handler != null) {
            handler.accept(normalized);
        }
    }

    private void handleDeviceCommandAck(WebSocketSession session, JsonNode payload) {
        WsDeviceSession ws = sessionManager.findBySession(session);
        if (ws == null) {
            sessionManager.sendDirectJson(session, Map.of("type", "error", "error", "Device not authenticated"));
            return;
        }
        String commandId = textOrNull(payload, "commandId");
        String rawStatus = textOrNull(payload, "status");
        String ackMessage = textOrNull(payload, "message");
        if (commandId == null || commandId.isBlank()) {
            return;
        }

        String normalizedStatus = normalizerService.normalizeWsAckStatus(rawStatus);
        Consumer<NormalizedCommandAck> handler = this.ackHandler;
        if (handler != null) {
            handler.accept(new NormalizedCommandAck(
                    commandId.trim(),
                    ws.droneId,
                    ws.deviceId,
                    getProtocolName(),
                    normalizedStatus,
                    ackMessage != null ? ackMessage : "WebSocket device ACK: " + normalizedStatus,
                    null));
        }
    }

    private void handleDeviceHeartbeat(WebSocketSession session) {
        WsDeviceSession ws = sessionManager.findBySession(session);
        if (ws == null) {
            sessionManager.sendDirectJson(session,
                    Map.of("type", "heartbeat_ack", "success", false, "error", "Device not connected"));
            return;
        }
        sessionManager.touchHeartbeatIfDue(ws);
        sessionManager.sendJson(ws, Map.of(
                "type", "heartbeat_ack",
                "success", true,
                "timestamp", ws.lastSeenAt.toString()));
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        return node.get(field).asText();
    }

    private static Double extractDouble(JsonNode node, String... keys) {
        if (node == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            JsonNode val = node.get(key);
            if (val != null && val.isNumber()) {
                return val.asDouble();
            }
        }
        return null;
    }

    private static Integer extractInt(JsonNode node, String... keys) {
        if (node == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            JsonNode val = node.get(key);
            if (val != null && val.isNumber()) {
                return val.asInt();
            }
        }
        return null;
    }
}
