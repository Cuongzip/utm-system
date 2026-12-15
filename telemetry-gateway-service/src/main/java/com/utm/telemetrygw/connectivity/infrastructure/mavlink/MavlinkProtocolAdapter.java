package com.utm.telemetrygw.connectivity.infrastructure.mavlink;

import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.application.port.ProtocolAdapter;
import com.utm.telemetrygw.connectivity.domain.model.ConnectedAdapterSession;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.model.OutboundDroneCommand;
import com.utm.telemetrygw.connectivity.domain.policy.MavlinkMissionGeometryPolicy;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkPeerRegistry.PeerDbAction;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import io.dronefleet.mavlink.MavlinkMessage;
import io.dronefleet.mavlink.common.Attitude;
import io.dronefleet.mavlink.common.BatteryStatus;
import io.dronefleet.mavlink.common.CommandAck;
import io.dronefleet.mavlink.common.GlobalPositionInt;
import io.dronefleet.mavlink.common.GpsRawInt;
import io.dronefleet.mavlink.common.MavCmd;
import io.dronefleet.mavlink.common.MissionAck;
import io.dronefleet.mavlink.common.MissionCurrent;
import io.dronefleet.mavlink.common.MissionItemReached;
import io.dronefleet.mavlink.common.MissionRequestInt;
import io.dronefleet.mavlink.common.RadioStatus;
import io.dronefleet.mavlink.common.Statustext;
import io.dronefleet.mavlink.common.SysStatus;
import io.dronefleet.mavlink.common.VfrHud;
import io.dronefleet.mavlink.minimal.Heartbeat;
import io.dronefleet.mavlink.minimal.MavType;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.SocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

@Component
@Slf4j
public class MavlinkProtocolAdapter implements ProtocolAdapter {

    private final MavlinkProperties properties;
    private final MavlinkMissionGeometryPolicy geometryPolicy;
    private final AtomicReference<Clock> clockRef;
    private final AtomicLong messagesRoutedCount = new AtomicLong();
    private final MavlinkUdpTransport transport;
    private final MavlinkPeerRegistry peerRegistry;
    private final MavlinkTelemetryAssembler telemetryAssembler;
    private final MavlinkMissionUploader missionUploader;
    private final MavlinkCommandDispatcher commandDispatcher;

    private final ThreadLocal<DatagramDeferredActions> deferredActions =
            ThreadLocal.withInitial(DatagramDeferredActions::new);

    private static final class DatagramDeferredActions {
        MavlinkPeerState peerToResolve;
        boolean resolveForceLog;
        MavlinkPeerState peerToUpdateSocket;

        void reset() {
            peerToResolve = null;
            resolveForceLog = false;
            peerToUpdateSocket = null;
        }
    }

    public MavlinkProtocolAdapter(
            MavlinkProperties properties,
            DeviceRegistrationRepository deviceRegistrationRepository,
            MessageNormalizerService normalizerService,
            MavlinkMissionGeometryPolicy geometryPolicy,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate,
            Clock clock) {
        this.properties = properties != null ? properties : new MavlinkProperties();
        this.geometryPolicy = geometryPolicy != null ? geometryPolicy : new MavlinkMissionGeometryPolicy();
        this.clockRef = new AtomicReference<>(clock != null ? clock : Clock.systemUTC());
        this.transport = new MavlinkUdpTransport(this.properties);
        this.peerRegistry = new MavlinkPeerRegistry(
                this.properties, deviceRegistrationRepository, normalizerService,
                deviceEventPublisher, transactionTemplate, this.clockRef);
        this.telemetryAssembler = new MavlinkTelemetryAssembler(this.messagesRoutedCount);
        this.missionUploader = new MavlinkMissionUploader(this.transport, this.geometryPolicy, this.messagesRoutedCount);
        this.commandDispatcher = new MavlinkCommandDispatcher(
                this.transport, this.missionUploader, this.geometryPolicy, normalizerService, this.messagesRoutedCount);
    }

    @PostConstruct
    public void start() {
        if (!properties.isEnabled()) {
            log.info("MAVLink UDP adapter disabled (utm.mavlink.enabled=false)");
            return;
        }
        startOnPort(properties.getUdpPort());
    }

    public void startOnPort(int port) {
        peerRegistry.ensureExecutorReady();
        transport.startOnPort(port, this::onMavlinkMessage, this::flushDatagramDeferredActions);
    }

    @PreDestroy
    public void shutdown() {
        transport.shutdown();
        peerRegistry.shutdown();
        commandDispatcher.clearAll();
        missionUploader.clearAll();
    }

    public int getBoundPort() {
        return transport.getBoundPort();
    }

    public void setClock(Clock clock) {
        clockRef.set(clock != null ? clock : Clock.systemUTC());
    }

    public long getRxParserCreationCount() {
        return transport.getRxParserCreationCount();
    }

    @Override
    public String getProtocolName() {
        return "mavlink";
    }

    @Override
    public boolean isEnabled() {
        return properties.isEnabled() && transport.isOpen();
    }

    @Override
    public boolean isDeviceConnected(String deviceId) {
        return peerRegistry.isDeviceConnected(deviceId);
    }

    @Override
    public void disconnectDevice(String deviceId) {
        Integer sysId = peerRegistry.disconnectDevice(deviceId);
        if (sysId != null) {
            commandDispatcher.removePeerCommands(sysId);
            missionUploader.removePeerUploads(sysId);
        }
    }

    @Override
    public Collection<ConnectedAdapterSession> getConnectedSessions() {
        return peerRegistry.getConnectedSessions();
    }

    @Override
    public long getMessagesRoutedCount() {
        return messagesRoutedCount.get();
    }

    @Override
    public void setTelemetryHandler(Consumer<NormalizedTelemetryMessage> telemetryHandler) {
        telemetryAssembler.setTelemetryHandler(telemetryHandler);
    }

    @Override
    public void setAckHandler(Consumer<NormalizedCommandAck> ackHandler) {
        commandDispatcher.setAckHandler(ackHandler);
        missionUploader.setAckHandler(ackHandler);
    }

    @Override
    public boolean sendCommand(String deviceId, OutboundDroneCommand command) {
        if (command == null || deviceId == null || deviceId.isBlank()) {
            return false;
        }
        MavlinkPeerState peer = peerRegistry.findPeerByDeviceId(deviceId);
        if (peer == null || peer.address == null) {
            return false;
        }
        return commandDispatcher.dispatch(peer, deviceId, command);
    }

    @Override
    public void pushTelemetryRate(String deviceId, double rateHz, long intervalMs) {
        MavlinkPeerState peer = peerRegistry.findPeerByDeviceId(deviceId);
        if (peer != null && peer.address != null) {
            commandDispatcher.pushTelemetryRate(peer, rateHz, intervalMs);
        }
    }

    @Override
    public boolean uploadFlightMission(String deviceId, List<double[]> waypointsLatLonAlt) {
        MavlinkPeerState peer = peerRegistry.findPeerByDeviceId(deviceId);
        if (peer == null || peer.address == null || waypointsLatLonAlt == null || waypointsLatLonAlt.isEmpty()) {
            return false;
        }
        List<double[]> snapshot = geometryPolicy.copyWaypoints(waypointsLatLonAlt);
        if (snapshot.isEmpty()) {
            return false;
        }
        peer.originalMissionWaypoints = snapshot;
        peer.departureHomeLat = snapshot.getFirst()[0];
        peer.departureHomeLon = snapshot.getFirst()[1];
        peer.hasDepartureHome = true;
        peer.missionModifiedByCommand = false;
        peer.holdingByOperator = false;

        double groundMsl = peer.hasPosition ? (peer.altitudeMsl - peer.altitudeAgl) : 0.0;
        missionUploader.sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_SET_HOME,
                0f, 0f, 0f, 0f, (float) peer.departureHomeLat, (float) peer.departureHomeLon, (float) groundMsl);
        return missionUploader.startMissionUpload(peer, snapshot, null, true, false);
    }

    @Override
    public void clearFlightMission(String deviceId) {
        MavlinkPeerState peer = peerRegistry.findPeerByDeviceId(deviceId);
        if (peer == null) {
            return;
        }
        peer.originalMissionWaypoints = List.of();
        peer.activeMissionWaypoints = List.of();
        peer.missionSeqToWaypointIdx = new int[0];
        peer.hasDepartureHome = false;
        peer.departureHomeLat = 0.0;
        peer.departureHomeLon = 0.0;
        peer.currentMissionSeq = 0;
        peer.missionModifiedByCommand = false;
        peer.holdingByOperator = false;
        peer.cruiseSpeedMs = MavlinkPeerState.PX4_DEFAULT_CRUISE_SPEED_MS;
    }

    @Scheduled(fixedRate = 1000)
    public void sendGcsHeartbeats() {
        if (!isEnabled()) {
            return;
        }
        peerRegistry.sendGcsHeartbeats(transport);
    }

    @Scheduled(fixedDelay = 5000)
    public void sweepStalePeers() {
        peerRegistry.sweepStalePeers(sysId -> {
            missionUploader.removePeerUploads(sysId);
            commandDispatcher.removePeerCommands(sysId);
        });
    }

    private void onMavlinkMessage(MavlinkMessage<?> msg, SocketAddress senderAddress) {
        Object payload = msg.getPayload();
        if (payload instanceof Heartbeat hb
                && hb.type() != null
                && hb.type().entry() == MavType.MAV_TYPE_GCS) {
            return;
        }
        int sysId = msg.getOriginSystemId();
        int compId = msg.getOriginComponentId();
        if (sysId <= 0 || sysId == properties.getGcsSystemId()) {
            return;
        }

        Instant nowInstant = clockRef.get().instant();
        long nowMs = nowInstant.toEpochMilli();
        ZonedDateTime nowUtc = ZonedDateTime.ofInstant(nowInstant, ZoneOffset.UTC);

        PeerDbAction action = peerRegistry.touchPeer(sysId, compId, senderAddress, nowInstant, nowUtc);
        MavlinkPeerState peer = action.peer();
        recordDeferredAction(action);

        if (payload instanceof Heartbeat hb) {
            peerRegistry.handleHeartbeat(peer, hb);
        } else if (payload instanceof GlobalPositionInt pos) {
            telemetryAssembler.handleGlobalPositionInt(peer, pos, nowMs, nowUtc);
        } else if (payload instanceof Attitude att) {
            telemetryAssembler.recordAttitude(peer, att, nowMs);
        } else if (payload instanceof SysStatus sys) {
            telemetryAssembler.recordSysStatus(peer, sys, nowMs);
        } else if (payload instanceof BatteryStatus bat) {
            telemetryAssembler.recordBatteryStatus(peer, bat, nowMs);
        } else if (payload instanceof GpsRawInt gps) {
            telemetryAssembler.recordGpsRawInt(peer, gps, nowMs);
        } else if (payload instanceof RadioStatus radio) {
            telemetryAssembler.recordRadioStatus(peer, radio, nowMs);
        } else if (payload instanceof VfrHud hud) {
            telemetryAssembler.recordVfrHud(peer, hud, nowMs);
        } else if (payload instanceof Statustext st) {
            telemetryAssembler.recordStatusText(peer, st, nowMs);
        } else if (payload instanceof CommandAck ack) {
            commandDispatcher.handleCommandAck(peer, ack);
        } else if (payload instanceof MissionCurrent missionCurrent) {
            peer.currentMissionSeq = missionUploader.resolveLogicalWaypointIndex(peer, missionCurrent.seq());
        } else if (payload instanceof MissionItemReached itemReached) {
            peer.currentMissionSeq = Math.max(
                    peer.currentMissionSeq,
                    missionUploader.resolveLogicalWaypointIndex(peer, itemReached.seq() + 1));
        } else if (payload instanceof MissionRequestInt reqInt) {
            missionUploader.handleMissionRequest(peer, reqInt.seq());
        } else if (payload instanceof MissionAck missionAck) {
            missionUploader.handleMissionAck(peer, missionAck);
        } else {
            Integer legacySeq = missionUploader.extractLegacyMissionRequestSeq(payload);
            if (legacySeq != null) {
                missionUploader.handleMissionRequest(peer, legacySeq);
            }
        }
    }

    private void recordDeferredAction(PeerDbAction action) {
        DatagramDeferredActions batch = deferredActions.get();
        if (action.needsResolve()) {
            if (batch.peerToResolve != null && batch.peerToResolve != action.peer()) {
                triggerResolution(batch.peerToResolve, batch.resolveForceLog);
                batch.resolveForceLog = false;
            }
            batch.peerToResolve = action.peer();
            batch.resolveForceLog = batch.resolveForceLog || action.forceLog();
        } else if (action.needsSocketUpdate()) {
            if (batch.peerToUpdateSocket != null && batch.peerToUpdateSocket != action.peer()) {
                peerRegistry.scheduleSocketUpdate(batch.peerToUpdateSocket);
            }
            batch.peerToUpdateSocket = action.peer();
        }
    }

    private void flushDatagramDeferredActions() {
        DatagramDeferredActions batch = deferredActions.get();
        if (batch.peerToResolve != null) {
            triggerResolution(batch.peerToResolve, batch.resolveForceLog);
        }
        if (batch.peerToUpdateSocket != null && batch.peerToUpdateSocket != batch.peerToResolve) {
            peerRegistry.scheduleSocketUpdate(batch.peerToUpdateSocket);
        }
        batch.reset();
    }

    private void triggerResolution(MavlinkPeerState peer, boolean forceLog) {
        peerRegistry.scheduleDeviceResolution(peer, forceLog, transport.isRunning(), pending -> {
            Instant nowInstant = clockRef.get().instant();
            telemetryAssembler.handleGlobalPositionInt(
                    pending.peer(), pending.position(),
                    nowInstant.toEpochMilli(), ZonedDateTime.ofInstant(nowInstant, ZoneOffset.UTC));
        });
    }
}
