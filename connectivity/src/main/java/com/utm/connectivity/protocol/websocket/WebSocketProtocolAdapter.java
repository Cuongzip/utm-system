package com.utm.connectivity.protocol.websocket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.connectivity.kafka.ConnectivityDeviceEventPublisher;
import com.utm.connectivity.model.DeviceCertificate;
import com.utm.connectivity.model.DeviceRegistration;
import com.utm.connectivity.model.enumeration.DeviceConnectionStatus;
import com.utm.connectivity.model.enumeration.DeviceRegistrationStatus;
import com.utm.connectivity.protocol.MessageNormalizerService;
import com.utm.connectivity.protocol.ProtocolAdapter;
import com.utm.connectivity.protocol.model.ConnectedAdapterSession;
import com.utm.connectivity.protocol.model.NormalizedCommandAck;
import com.utm.connectivity.protocol.model.NormalizedTelemetryMessage;
import com.utm.connectivity.protocol.model.OutboundDroneCommand;
import com.utm.connectivity.repository.DeviceCertificateRepository;
import com.utm.connectivity.repository.DeviceRegistrationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

@Component
@Slf4j
public class WebSocketProtocolAdapter extends TextWebSocketHandler implements ProtocolAdapter {

    private static final long HEARTBEAT_DB_TOUCH_INTERVAL_MS = 5_000L;

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final DeviceCertificateRepository deviceCertificateRepository;
    private final MessageNormalizerService normalizerService;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;

    private final Map<String, WsDeviceSession> sessionsByDeviceId = new ConcurrentHashMap<>();
    private final Map<String, String> sessionIdToDeviceId = new ConcurrentHashMap<>();
    private final AtomicLong messagesRoutedCount = new AtomicLong();

    private volatile Consumer<NormalizedTelemetryMessage> telemetryHandler;
    private volatile Consumer<NormalizedCommandAck> ackHandler;

    public WebSocketProtocolAdapter(
            DeviceRegistrationRepository deviceRegistrationRepository,
            DeviceCertificateRepository deviceCertificateRepository,
            MessageNormalizerService normalizerService) {
        this(deviceRegistrationRepository, deviceCertificateRepository, normalizerService, null, null);
    }

    @Autowired
    public WebSocketProtocolAdapter(
            DeviceRegistrationRepository deviceRegistrationRepository,
            DeviceCertificateRepository deviceCertificateRepository,
            MessageNormalizerService normalizerService,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.deviceCertificateRepository = deviceCertificateRepository;
        this.normalizerService = normalizerService;
        this.deviceEventPublisher = deviceEventPublisher;
        this.transactionTemplate = transactionTemplate;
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
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        WsDeviceSession ws = sessionsByDeviceId.get(deviceId);
        return ws != null && ws.session.isOpen();
    }

    @Override
    public void disconnectDevice(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return;
        }
        WsDeviceSession ws = sessionsByDeviceId.remove(deviceId.trim());
        if (ws != null) {
            sessionIdToDeviceId.remove(ws.session.getId());
            if (ws.session.isOpen()) {
                try {
                    ws.session.close(CloseStatus.POLICY_VIOLATION);
                } catch (Exception ex) {
                    log.debug("Failed to close revoked WebSocket session for device {}: {}", deviceId, ex.getMessage());
                }
            }
        }
    }

    @Override
    public Collection<ConnectedAdapterSession> getConnectedSessions() {
        List<ConnectedAdapterSession> result = new ArrayList<>();
        for (WsDeviceSession ws : sessionsByDeviceId.values()) {
            if (ws.session.isOpen()) {
                result.add(new ConnectedAdapterSession(
                        ws.deviceId,
                        ws.deviceIdentifier,
                        ws.droneId,
                        getProtocolName(),
                        "ws://" + ws.session.getId(),
                        ws.connectedAt,
                        ws.lastSeenAt
                ));
            }
        }
        return result;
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
        WsDeviceSession ws = sessionsByDeviceId.get(deviceId);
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
        boolean sent = sendJson(ws, Map.of("type", "device_command", "payload", payload));
        if (sent) {
            messagesRoutedCount.incrementAndGet();
        }
        return sent;
    }

    @Override
    public void pushTelemetryRate(String deviceId, double rateHz, long intervalMs) {
        WsDeviceSession ws = sessionsByDeviceId.get(deviceId);
        if (ws == null || !ws.session.isOpen()) {
            return;
        }
        sendJson(ws, Map.of(
                "type", "telemetry_rate_change",
                "payload", Map.of("rateHz", rateHz, "intervalMs", intervalMs)
        ));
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
            sendDirectJson(session, Map.of("type", "error", "error", "Invalid JSON payload"));
            return;
        }

        String msgType = textOrNull(root, "type");
        if (msgType == null || msgType.isBlank()) {
            sendDirectJson(session, Map.of("type", "error", "error", "Missing message type"));
            return;
        }
        JsonNode payload = root.has("payload") && root.get("payload").isObject() ? root.get("payload") : root;

        switch (msgType.trim().toLowerCase(Locale.ROOT)) {
            case "device_connect" -> handleDeviceConnect(session, payload);
            case "device_telemetry" -> handleDeviceTelemetry(session, payload);
            case "device_command_ack" -> handleDeviceCommandAck(session, payload);
            case "device_heartbeat" -> handleDeviceHeartbeat(session);
            default -> sendDirectJson(session, Map.of("type", "error", "error", "Unsupported message type: " + msgType));
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        String deviceId = sessionIdToDeviceId.remove(session.getId());
        if (deviceId == null) {
            return;
        }
        WsDeviceSession existing = sessionsByDeviceId.get(deviceId);
        if (existing != null && existing.session.getId().equals(session.getId())) {
            sessionsByDeviceId.remove(deviceId, existing);
            markDeviceOffline(deviceId);
            log.info("WebSocket device disconnected: {} (session={})", existing.deviceIdentifier, session.getId());
        }
    }

    private void handleDeviceConnect(WebSocketSession session, JsonNode data) {
        String authMethod = textOrNull(data, "authMethod");
        String certFingerprint = textOrNull(data, "certificateFingerprint");
        String deviceIdentifier = textOrNull(data, "deviceIdentifier");

        Optional<DeviceRegistration> regOpt;
        if ("certificate".equalsIgnoreCase(authMethod) && certFingerprint != null && !certFingerprint.isBlank()) {
            regOpt = authenticateByCertificate(certFingerprint.trim());
        } else if (deviceIdentifier != null && !deviceIdentifier.isBlank()) {
            regOpt = deviceRegistrationRepository.findByDeviceIdentifierIgnoreCaseAndRegistrationStatusNot(
                    deviceIdentifier.trim(), DeviceRegistrationStatus.REVOKED);
        } else {
            sendDirectJson(session, Map.of(
                    "type", "device_connected",
                    "success", false,
                    "error", "Provide certificateFingerprint or deviceIdentifier"));
            return;
        }

        if (regOpt.isEmpty()) {
            sendDirectJson(session, Map.of(
                    "type", "device_connected",
                    "success", false,
                    "error", "Device not registered or certificate invalid"));
            return;
        }

        DeviceRegistration reg = regOpt.get();
        if (reg.getRegistrationStatus() != DeviceRegistrationStatus.ACTIVE) {
            sendDirectJson(session, Map.of(
                    "type", "device_connected",
                    "success", false,
                    "error", "Device registration is not active"));
            return;
        }

        WsDeviceSession previous = sessionsByDeviceId.get(reg.getId());
        if (previous != null && !previous.session.getId().equals(session.getId())) {
            sessionIdToDeviceId.remove(previous.session.getId());
            sendJson(previous, Map.of("type", "device_disconnect", "payload", Map.of("reason", "replaced")));
            try {
                if (previous.session.isOpen()) {
                    previous.session.close(CloseStatus.NORMAL);
                }
            } catch (IOException ignored) {
            }
        }

        WsDeviceSession wsSession = new WsDeviceSession(
                reg.getId(),
                reg.getDeviceIdentifier(),
                reg.getDroneId(),
                session);
        sessionsByDeviceId.put(reg.getId(), wsSession);
        sessionIdToDeviceId.put(session.getId(), reg.getId());

        runInTransaction(() -> {
            DeviceConnectionStatus previousStatus = reg.getConnectionStatus();
            reg.setConnectionStatus(DeviceConnectionStatus.ONLINE);
            reg.setSocketId(session.getId());
            reg.setLastSeenAt(ZonedDateTime.now(ZoneOffset.UTC));
            DeviceRegistration saved = deviceRegistrationRepository.save(reg);
            if (previousStatus != DeviceConnectionStatus.ONLINE && deviceEventPublisher != null) {
                deviceEventPublisher.publishDeviceConnected(saved != null ? saved : reg);
            }
        });

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("type", "device_connected");
        response.put("success", true);
        response.put("deviceId", reg.getId());
        response.put("deviceIdentifier", reg.getDeviceIdentifier());
        response.put("droneId", reg.getDroneId());
        sendJson(wsSession, response);
        log.info("WebSocket device authenticated: {} (session={})", reg.getDeviceIdentifier(), session.getId());
    }

    private Optional<DeviceRegistration> authenticateByCertificate(String fingerprint) {
        Optional<DeviceCertificate> certOpt = deviceCertificateRepository
                .findByFingerprintIgnoreCaseAndRevokedAtIsNull(fingerprint);
        if (certOpt.isPresent()) {
            DeviceCertificate cert = certOpt.get();
            ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
            if (cert.getExpiresAt() != null && now.isAfter(cert.getExpiresAt())) {
                return Optional.empty();
            }
            return deviceRegistrationRepository.findById(cert.getDeviceRegistrationId())
                    .filter(reg -> reg.getRegistrationStatus() != DeviceRegistrationStatus.REVOKED);
        }
        return Optional.empty();
    }

    private void handleDeviceTelemetry(WebSocketSession session, JsonNode payload) {
        WsDeviceSession ws = findSession(session);
        if (ws == null) {
            sendDirectJson(session, Map.of("type", "error", "error", "Device not authenticated"));
            return;
        }
        if (ws.droneId == null || ws.droneId.isBlank()) {
            return;
        }
        ws.lastSeenAt = ZonedDateTime.now(ZoneOffset.UTC);

        Double lat = extractDouble(payload, "latitude", "lat");
        Double lon = extractDouble(payload, "longitude", "lon", "lng");
        Double alt = extractDouble(payload, "altitude", "alt");
        Double altAgl = extractDouble(payload, "altitudeAgl", "relativeAltitude");
        Double speed = extractDouble(payload, "speed", "groundspeed");
        Double verticalSpeed = extractDouble(payload, "verticalSpeed", "climb");
        Double heading = extractDouble(payload, "heading", "hdg");
        Double pitch = extractDouble(payload, "pitch");
        Double roll = extractDouble(payload, "roll");
        Double yaw = extractDouble(payload, "yaw");
        Double batteryPct = extractDouble(payload, "batteryPercentage", "batteryLevel");
        Double batteryVoltage = extractDouble(payload, "batteryVoltage");
        Double batteryTemp = extractDouble(payload, "batteryTemperature");
        Double signalStrength = extractDouble(payload, "signalStrength");
        Double gpsHdop = extractDouble(payload, "gpsHdop");
        Integer gpsSatellites = extractInt(payload, "gpsSatellites", "satellites");
        String flightMode = textOrNull(payload, "flightMode");
        String systemStatus = textOrNull(payload, "systemStatus");
        Boolean armed = payload.has("armed") && payload.get("armed").isBoolean() ? payload.get("armed").asBoolean() : null;

        NormalizedTelemetryMessage normalized = new NormalizedTelemetryMessage(
                ws.deviceId,
                ws.deviceIdentifier,
                ws.droneId,
                getProtocolName(),
                lat,
                lon,
                alt,
                altAgl,
                speed,
                verticalSpeed,
                heading,
                pitch,
                roll,
                yaw,
                batteryPct,
                batteryVoltage,
                batteryTemp,
                null,
                signalStrength,
                gpsHdop,
                gpsSatellites,
                flightMode,
                systemStatus,
                armed,
                null,
                null,
                ZonedDateTime.now(ZoneOffset.UTC)
        );

        messagesRoutedCount.incrementAndGet();
        Consumer<NormalizedTelemetryMessage> handler = this.telemetryHandler;
        if (handler != null) {
            handler.accept(normalized);
        }
    }

    private void handleDeviceCommandAck(WebSocketSession session, JsonNode payload) {
        WsDeviceSession ws = findSession(session);
        if (ws == null) {
            sendDirectJson(session, Map.of("type", "error", "error", "Device not authenticated"));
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
                    null
            ));
        }
    }

    private void handleDeviceHeartbeat(WebSocketSession session) {
        WsDeviceSession ws = findSession(session);
        if (ws == null) {
            sendDirectJson(session, Map.of("type", "heartbeat_ack", "success", false, "error", "Device not connected"));
            return;
        }
        ws.lastSeenAt = ZonedDateTime.now(ZoneOffset.UTC);
        long nowMs = System.currentTimeMillis();
        long prevTouchMs = ws.lastDbTouchMs.get();
        if (nowMs - prevTouchMs >= HEARTBEAT_DB_TOUCH_INTERVAL_MS
                && ws.lastDbTouchMs.compareAndSet(prevTouchMs, nowMs)) {
            try {
                runInTransaction(() -> {
                    Optional<DeviceRegistration> regOpt = deviceRegistrationRepository.findById(ws.deviceId);
                    if (regOpt.isPresent()) {
                        DeviceRegistration reg = regOpt.get();
                        if (reg.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED) {
                            return;
                        }
                        if (reg.getConnectionStatus() != DeviceConnectionStatus.ONLINE) {
                            reg.setConnectionStatus(DeviceConnectionStatus.ONLINE);
                            reg.setLastSeenAt(ws.lastSeenAt);
                            DeviceRegistration saved = deviceRegistrationRepository.save(reg);
                            if (deviceEventPublisher != null) {
                                deviceEventPublisher.publishDeviceConnected(saved != null ? saved : reg);
                            }
                            return;
                        }
                    }
                    deviceRegistrationRepository.touchPresence(ws.deviceId, DeviceConnectionStatus.ONLINE, ws.lastSeenAt);
                });
            } catch (Exception ex) {
                log.debug("Failed to touch heartbeat presence for WebSocket device {}: {}", ws.deviceId, ex.getMessage());
            }
        }
        sendJson(ws, Map.of(
                "type", "heartbeat_ack",
                "success", true,
                "timestamp", ws.lastSeenAt.toString()
        ));
    }

    private WsDeviceSession findSession(WebSocketSession session) {
        String deviceId = sessionIdToDeviceId.get(session.getId());
        return deviceId != null ? sessionsByDeviceId.get(deviceId) : null;
    }

    private void markDeviceOffline(String deviceId) {
        try {
            runInTransaction(() -> deviceRegistrationRepository.findById(deviceId).ifPresent(reg -> {
                DeviceConnectionStatus previousStatus = reg.getConnectionStatus();
                reg.setConnectionStatus(DeviceConnectionStatus.OFFLINE);
                reg.setSocketId(null);
                DeviceRegistration saved = deviceRegistrationRepository.save(reg);
                if (previousStatus == DeviceConnectionStatus.ONLINE && deviceEventPublisher != null) {
                    deviceEventPublisher.publishDeviceDisconnected(saved != null ? saved : reg);
                }
            }));
        } catch (Exception ex) {
            log.debug("Failed to mark WebSocket device {} offline: {}", deviceId, ex.getMessage());
        }
    }

    private void runInTransaction(Runnable action) {
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> action.run());
        } else {
            action.run();
        }
    }

    private boolean sendJson(WsDeviceSession ws, Object payload) {
        if (ws == null || !ws.session.isOpen()) {
            return false;
        }
        ws.sendLock.lock();
        try {
            return sendDirectJson(ws.session, payload);
        } finally {
            ws.sendLock.unlock();
        }
    }

    private boolean sendDirectJson(WebSocketSession session, Object payload) {
        if (session == null || !session.isOpen()) {
            return false;
        }
        try {
            String json = objectMapper.writeValueAsString(payload);
            session.sendMessage(new TextMessage(json));
            return true;
        } catch (Exception ex) {
            log.debug("Failed sending WebSocket JSON to session {}: {}", session.getId(), ex.getMessage());
            return false;
        }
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

    private static final class WsDeviceSession {
        final String deviceId;
        final String deviceIdentifier;
        final String droneId;
        final WebSocketSession session;
        final ZonedDateTime connectedAt = ZonedDateTime.now(ZoneOffset.UTC);
        volatile ZonedDateTime lastSeenAt = ZonedDateTime.now(ZoneOffset.UTC);
        final ReentrantLock sendLock = new ReentrantLock();
        final AtomicLong lastDbTouchMs = new AtomicLong(System.currentTimeMillis());

        WsDeviceSession(String deviceId, String deviceIdentifier, String droneId, WebSocketSession session) {
            this.deviceId = deviceId;
            this.deviceIdentifier = deviceIdentifier;
            this.droneId = droneId;
            this.session = session;
        }
    }
}
