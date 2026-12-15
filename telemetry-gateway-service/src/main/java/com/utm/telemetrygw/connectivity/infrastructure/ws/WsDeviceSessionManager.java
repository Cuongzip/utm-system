package com.utm.telemetrygw.connectivity.infrastructure.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.telemetrygw.connectivity.domain.model.ConnectedAdapterSession;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceCertificate;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceCertificateRepository;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

@Slf4j
final class WsDeviceSessionManager {

    private static final long HEARTBEAT_DB_TOUCH_INTERVAL_MS = 5_000L;

    static final class WsDeviceSession {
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

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final DeviceCertificateRepository deviceCertificateRepository;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;

    private final Map<String, WsDeviceSession> sessionsByDeviceId = new ConcurrentHashMap<>();
    private final Map<String, String> sessionIdToDeviceId = new ConcurrentHashMap<>();

    WsDeviceSessionManager(
            DeviceRegistrationRepository deviceRegistrationRepository,
            DeviceCertificateRepository deviceCertificateRepository,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.deviceCertificateRepository = deviceCertificateRepository;
        this.deviceEventPublisher = deviceEventPublisher;
        this.transactionTemplate = transactionTemplate;
    }

    boolean isDeviceConnected(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        WsDeviceSession ws = sessionsByDeviceId.get(deviceId);
        return ws != null && ws.session.isOpen();
    }

    WsDeviceSession getByDeviceId(String deviceId) {
        return deviceId != null ? sessionsByDeviceId.get(deviceId) : null;
    }

    WsDeviceSession findBySession(WebSocketSession session) {
        String deviceId = sessionIdToDeviceId.get(session.getId());
        return deviceId != null ? sessionsByDeviceId.get(deviceId) : null;
    }

    Collection<ConnectedAdapterSession> getConnectedSessions() {
        List<ConnectedAdapterSession> result = new ArrayList<>();
        for (WsDeviceSession ws : sessionsByDeviceId.values()) {
            if (ws.session.isOpen()) {
                result.add(new ConnectedAdapterSession(
                        ws.deviceId,
                        ws.deviceIdentifier,
                        ws.droneId,
                        "websocket",
                        "ws://" + ws.session.getId(),
                        ws.connectedAt,
                        ws.lastSeenAt));
            }
        }
        return result;
    }

    Optional<DeviceRegistration> authenticateByCertificate(String fingerprint) {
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

    Optional<DeviceRegistration> findById(String deviceId) {
        return deviceRegistrationRepository.findById(deviceId);
    }

    Optional<DeviceRegistration> authenticateByIdentifier(String deviceIdentifier) {
        return deviceRegistrationRepository.findByDeviceIdentifierIgnoreCaseAndRegistrationStatusNot(
                deviceIdentifier, DeviceRegistrationStatus.REVOKED);
    }

    WsDeviceSession bindSession(WebSocketSession session, DeviceRegistration reg) {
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
                reg.getId(), reg.getDeviceIdentifier(), reg.getDroneId(), session);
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
        return wsSession;
    }

    void disconnectDevice(String deviceId) {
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

    void handleSessionClosed(WebSocketSession session) {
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

    void touchHeartbeatIfDue(WsDeviceSession ws) {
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
    }

    boolean sendJson(WsDeviceSession ws, Object payload) {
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

    boolean sendDirectJson(WebSocketSession session, Object payload) {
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
}
