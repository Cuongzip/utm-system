package com.utm.telemetrygw.connectivity.infrastructure.mavlink;

import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.domain.model.ConnectedAdapterSession;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import io.dronefleet.mavlink.common.GlobalPositionInt;
import io.dronefleet.mavlink.minimal.Heartbeat;
import io.dronefleet.mavlink.minimal.MavAutopilot;
import io.dronefleet.mavlink.minimal.MavState;
import io.dronefleet.mavlink.minimal.MavType;
import io.dronefleet.mavlink.util.EnumValue;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.net.SocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

@Slf4j
public class MavlinkPeerRegistry {

    private static final long RESOLUTION_RETRY_INTERVAL_MS = 5_000L;
    private static final Heartbeat GCS_HEARTBEAT = Heartbeat.builder()
            .type(MavType.MAV_TYPE_GCS)
            .autopilot(MavAutopilot.MAV_AUTOPILOT_INVALID)
            .baseMode(EnumValue.create(0))
            .customMode(0L)
            .systemStatus(MavState.MAV_STATE_ACTIVE)
            .mavlinkVersion(3)
            .build();

    record PeerDbAction(MavlinkPeerState peer, boolean needsResolve, boolean forceLog, boolean needsSocketUpdate) {
    }

    private final MavlinkProperties properties;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final MessageNormalizerService normalizerService;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final AtomicReference<Clock> clockRef;

    private final Map<Integer, MavlinkPeerState> peersBySysId = new ConcurrentHashMap<>();
    private final Map<String, Integer> deviceIdToSysId = new ConcurrentHashMap<>();
    private volatile ExecutorService dbTaskExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public MavlinkPeerRegistry(
            MavlinkProperties properties,
            DeviceRegistrationRepository deviceRegistrationRepository,
            MessageNormalizerService normalizerService,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate,
            AtomicReference<Clock> clockRef) {
        this.properties = properties;
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.normalizerService = normalizerService;
        this.deviceEventPublisher = deviceEventPublisher;
        this.transactionTemplate = transactionTemplate;
        this.clockRef = clockRef;
    }

    public void ensureExecutorReady() {
        if (dbTaskExecutor.isShutdown()) {
            dbTaskExecutor = Executors.newVirtualThreadPerTaskExecutor();
        }
    }

    public void shutdown() {
        dbTaskExecutor.shutdownNow();
        peersBySysId.clear();
        deviceIdToSysId.clear();
    }

    public boolean isDeviceConnected(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        Integer sysId = deviceIdToSysId.get(deviceId);
        return sysId != null && peersBySysId.containsKey(sysId);
    }

    public MavlinkPeerState findPeerByDeviceId(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return null;
        }
        Integer sysId = deviceIdToSysId.get(deviceId);
        return sysId != null ? peersBySysId.get(sysId) : null;
    }

    public Integer disconnectDevice(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return null;
        }
        Integer sysId = deviceIdToSysId.remove(deviceId.trim());
        if (sysId != null) {
            peersBySysId.remove(sysId);
            log.info("Disconnected MAVLink peer sysId={} for device {}", sysId, deviceId);
        }
        return sysId;
    }

    public Collection<ConnectedAdapterSession> getConnectedSessions() {
        List<ConnectedAdapterSession> sessions = new ArrayList<>();
        for (MavlinkPeerState peer : peersBySysId.values()) {
            if (peer.deviceId != null) {
                sessions.add(new ConnectedAdapterSession(
                        peer.deviceId,
                        peer.deviceIdentifier,
                        peer.droneId,
                        "mavlink",
                        peer.endpointString(),
                        peer.connectedAt,
                        peer.lastSeenAt));
            }
        }
        return sessions;
    }

    public PeerDbAction touchPeer(
            int sysId,
            int compId,
            SocketAddress senderAddress,
            Instant nowInstant,
            ZonedDateTime nowUtc) {
        MavlinkPeerState peer = peersBySysId.computeIfAbsent(sysId, id -> new MavlinkPeerState(id, nowInstant, nowUtc));
        boolean endpointChanged = !Objects.equals(peer.address, senderAddress);
        peer.address = senderAddress;
        if (compId > 0) {
            peer.componentId = compId;
        }
        peer.lastSeenInstant = nowInstant;
        peer.lastSeenAt = nowUtc;

        if (peer.deviceId == null) {
            return new PeerDbAction(peer, true, endpointChanged, false);
        }
        if (endpointChanged) {
            return new PeerDbAction(peer, false, false, true);
        }
        return new PeerDbAction(peer, false, false, false);
    }

    public void handleHeartbeat(MavlinkPeerState peer, Heartbeat hb) {
        if (hb.type() != null && hb.type().entry() == MavType.MAV_TYPE_GCS) {
            return;
        }
        peer.autopilotType = hb.autopilot() != null ? hb.autopilot().value() : 0;
        int baseMode = hb.baseMode() != null ? hb.baseMode().value() : 0;
        peer.armed = (baseMode & 128) != 0;
        peer.flightMode = normalizerService.decodeFlightMode(peer.autopilotType, hb.customMode(), baseMode);
        int stateCode = hb.systemStatus() != null ? hb.systemStatus().value() : 0;
        peer.systemStatus = normalizerService.decodeSystemStatus(stateCode);
    }

    public void sendGcsHeartbeats(MavlinkUdpTransport transport) {
        if (!transport.isOpen() || peersBySysId.isEmpty()) {
            return;
        }
        byte[] frame;
        try {
            frame = transport.serializeMavlink2(GCS_HEARTBEAT);
        } catch (IOException ex) {
            log.debug("Failed to serialize GCS heartbeat: {}", ex.getMessage());
            return;
        }
        for (MavlinkPeerState peer : peersBySysId.values()) {
            SocketAddress target = peer.address;
            if (target != null) {
                try {
                    transport.sendRawFrame(target, frame);
                } catch (IOException ex) {
                    log.debug("Failed to send GCS heartbeat to {}: {}", peer.endpointString(), ex.getMessage());
                }
            }
        }
    }

    public void sweepStalePeers(IntConsumer onPeerRemoved) {
        Instant cutoff = clockRef.get().instant().minusSeconds(Math.max(5, properties.getPeerTimeoutSeconds()));
        List<MavlinkPeerState> expired = new ArrayList<>();
        for (MavlinkPeerState peer : peersBySysId.values()) {
            if (peer.lastSeenInstant.isBefore(cutoff)) {
                expired.add(peer);
            }
        }
        for (MavlinkPeerState peer : expired) {
            peersBySysId.remove(peer.systemId);
            if (onPeerRemoved != null) {
                onPeerRemoved.accept(peer.systemId);
            }
            if (peer.deviceId != null) {
                deviceIdToSysId.remove(peer.deviceId, peer.systemId);
                markDeviceOffline(peer.deviceId);
            }
            log.info("MAVLink peer sysId={} ({}) timed out after {}s without HEARTBEAT",
                    peer.systemId, peer.endpointString(), properties.getPeerTimeoutSeconds());
        }
    }

    public void scheduleDeviceResolution(
            MavlinkPeerState peer,
            boolean forceLog,
            boolean transportRunning,
            Consumer<PendingInitialPosition> onPendingPosition) {
        long nowMs = System.currentTimeMillis();
        if (peer.deviceId != null || nowMs - peer.lastResolutionAttemptMs < RESOLUTION_RETRY_INTERVAL_MS) {
            return;
        }
        if (!peer.resolutionInFlight.compareAndSet(false, true)) {
            return;
        }
        peer.lastResolutionAttemptMs = nowMs;
        try {
            dbTaskExecutor.execute(() -> {
                try {
                    tryResolveDeviceRegistration(peer, forceLog, transportRunning, onPendingPosition);
                } catch (Exception ex) {
                    log.debug("Async MAVLink device resolution failed for sysId={}: {}", peer.systemId, ex.getMessage());
                } finally {
                    peer.resolutionInFlight.set(false);
                }
            });
        } catch (RejectedExecutionException ex) {
            peer.resolutionInFlight.set(false);
        }
    }

    public void scheduleSocketUpdate(MavlinkPeerState peer) {
        if (peer.deviceId == null || !peer.socketUpdateInFlight.compareAndSet(false, true)) {
            return;
        }
        try {
            dbTaskExecutor.execute(() -> {
                try {
                    updateDeviceOnlineSocket(peer);
                } finally {
                    peer.socketUpdateInFlight.set(false);
                }
            });
        } catch (RejectedExecutionException ex) {
            peer.socketUpdateInFlight.set(false);
        }
    }

    public record PendingInitialPosition(MavlinkPeerState peer, GlobalPositionInt position) {
    }

    private void tryResolveDeviceRegistration(
            MavlinkPeerState peer,
            boolean forceLog,
            boolean transportRunning,
            Consumer<PendingInitialPosition> onPendingPosition) {
        Optional<DeviceRegistration> match = findMatchingDevice(peer.systemId);
        if (match.isPresent()) {
            if (!transportRunning || peersBySysId.get(peer.systemId) != peer) {
                return;
            }
            DeviceRegistration reg = match.get();
            peer.deviceIdentifier = reg.getDeviceIdentifier();
            peer.droneId = reg.getDroneId();
            peer.deviceId = reg.getId();
            deviceIdToSysId.put(reg.getId(), peer.systemId);
            GlobalPositionInt pendingPos = peer.pendingInitialPosition.getAndSet(null);
            if (pendingPos != null && onPendingPosition != null) {
                onPendingPosition.accept(new PendingInitialPosition(peer, pendingPos));
            }
            updateDeviceOnlineSocket(peer);
            log.info("Bound MAVLink sysId={} ({}) to device '{}' (drone={})",
                    peer.systemId, peer.endpointString(), reg.getDeviceIdentifier(), reg.getDroneId());
        } else if (forceLog || !peer.warnedUnregistered) {
            peer.warnedUnregistered = true;
            log.warn("Received MAVLink packet from unregistered sysId={} at {}. Register a device with identifier 'PX4-{}' or metadata.mavlinkSystemId={}",
                    peer.systemId, peer.endpointString(), peer.systemId, peer.systemId);
        }
    }

    private Optional<DeviceRegistration> findMatchingDevice(int sysId) {
        List<DeviceRegistration> activeDevices = deviceRegistrationRepository
                .findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED);
        if (activeDevices == null || activeDevices.isEmpty()) {
            return Optional.empty();
        }
        for (DeviceRegistration dev : activeDevices) {
            if (matchesMetadataSysId(dev.getMetadata(), sysId)) {
                return Optional.of(dev);
            }
        }
        String px4Id = "PX4-" + sysId;
        String mavId = "MAVLINK-SYS-" + sysId;
        for (DeviceRegistration dev : activeDevices) {
            String ident = dev.getDeviceIdentifier();
            if (ident != null && (px4Id.equalsIgnoreCase(ident.trim()) || mavId.equalsIgnoreCase(ident.trim()))) {
                return Optional.of(dev);
            }
        }
        return Optional.empty();
    }

    private static boolean matchesMetadataSysId(Map<String, Object> metadata, int sysId) {
        if (metadata == null || metadata.isEmpty()) {
            return false;
        }
        Object raw = metadata.get("mavlinkSystemId");
        if (raw == null) {
            raw = metadata.get("sysId");
        }
        if (raw instanceof Number n) {
            return n.intValue() == sysId;
        }
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return Integer.parseInt(s.trim()) == sysId;
            } catch (NumberFormatException ignored) {
                return false;
            }
        }
        return false;
    }

    private void updateDeviceOnlineSocket(MavlinkPeerState peer) {
        if (peer.deviceId == null) {
            return;
        }
        try {
            runInTransaction(() -> deviceRegistrationRepository.findById(peer.deviceId).ifPresent(reg -> {
                if (reg.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED) {
                    return;
                }
                DeviceConnectionStatus previousStatus = reg.getConnectionStatus();
                reg.setConnectionStatus(DeviceConnectionStatus.ONLINE);
                reg.setSocketId(peer.endpointString());
                reg.setLastSeenAt(ZonedDateTime.now(ZoneOffset.UTC));
                DeviceRegistration saved = deviceRegistrationRepository.save(reg);
                if (previousStatus != DeviceConnectionStatus.ONLINE && deviceEventPublisher != null) {
                    deviceEventPublisher.publishDeviceConnected(saved != null ? saved : reg);
                }
            }));
        } catch (Exception ex) {
            log.debug("Failed to update socketId for device {}: {}", peer.deviceId, ex.getMessage());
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
            log.debug("Failed to mark MAVLink device {} offline: {}", deviceId, ex.getMessage());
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
