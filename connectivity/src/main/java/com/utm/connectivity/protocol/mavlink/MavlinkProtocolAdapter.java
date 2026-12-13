package com.utm.connectivity.protocol.mavlink;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.connectivity.kafka.ConnectivityDeviceEventPublisher;
import com.utm.connectivity.model.DeviceRegistration;
import com.utm.connectivity.model.enumeration.DeviceConnectionStatus;
import com.utm.connectivity.model.enumeration.DeviceRegistrationStatus;
import com.utm.connectivity.protocol.MessageNormalizerService;
import com.utm.connectivity.protocol.ProtocolAdapter;
import com.utm.connectivity.protocol.model.ConnectedAdapterSession;
import com.utm.connectivity.protocol.model.NormalizedCommandAck;
import com.utm.connectivity.protocol.model.NormalizedTelemetryMessage;
import com.utm.connectivity.protocol.model.OutboundDroneCommand;
import com.utm.connectivity.repository.DeviceRegistrationRepository;
import io.dronefleet.mavlink.MavlinkConnection;
import io.dronefleet.mavlink.MavlinkMessage;
import io.dronefleet.mavlink.common.Attitude;
import io.dronefleet.mavlink.common.BatteryStatus;
import io.dronefleet.mavlink.common.CommandAck;
import io.dronefleet.mavlink.common.CommandInt;
import io.dronefleet.mavlink.common.CommandLong;
import io.dronefleet.mavlink.common.GlobalPositionInt;
import io.dronefleet.mavlink.common.GpsRawInt;
import io.dronefleet.mavlink.common.MavCmd;
import io.dronefleet.mavlink.common.MavFrame;
import io.dronefleet.mavlink.common.MavMissionResult;
import io.dronefleet.mavlink.common.MavMissionType;
import io.dronefleet.mavlink.common.MavResult;
import io.dronefleet.mavlink.common.MissionAck;
import io.dronefleet.mavlink.common.MissionCount;
import io.dronefleet.mavlink.common.MissionCurrent;
import io.dronefleet.mavlink.common.MissionItemInt;
import io.dronefleet.mavlink.common.MissionItemReached;
import io.dronefleet.mavlink.common.MissionRequestInt;
import io.dronefleet.mavlink.common.RadioStatus;
import io.dronefleet.mavlink.common.Statustext;
import io.dronefleet.mavlink.common.SysStatus;
import io.dronefleet.mavlink.common.VfrHud;
import io.dronefleet.mavlink.minimal.Heartbeat;
import io.dronefleet.mavlink.minimal.MavAutopilot;
import io.dronefleet.mavlink.minimal.MavState;
import io.dronefleet.mavlink.minimal.MavType;
import io.dronefleet.mavlink.util.EnumValue;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

@Component
@Slf4j
public class MavlinkProtocolAdapter implements ProtocolAdapter {

    private static final int UDP_BUFFER_SIZE = 4096;
    private static final int DEFAULT_MAV_COMPONENT = 1;
    private static final float PX4_DEFAULT_TAKEOFF_ALT_M = 20.0f;
    private static final float PX4_DEFAULT_CRUISE_SPEED_MS = 15.0f;
    private static final double PX4_DEFAULT_MAX_DESCENT_SPEED_MS = 1.5;
    private static final double DESCENT_GLIDE_SPEED_MARGIN = 0.90;
    private static final double MIN_APPROACH_SPEED_MS = 2.5;
    private static final double DESCENT_SPEED_TRIGGER_RATIO = 0.85;
    private static final double MIN_SLOPED_DESCENT_DROP_M = 10.0;
    private static final double MIN_SLOPED_DESCENT_HORIZ_M = 15.0;
    private static final double APPROACH_DECEL_MPS2 = 2.0;
    private static final double APPROACH_DECEL_SETTLE_M = 15.0;
    private static final double MIN_DECEL_LEAD_M = 25.0;
    private static final double MAX_DECEL_LEAD_M = 120.0;
    private static final double MIN_DECEL_SPLIT_REMAINDER_M = 15.0;
    private static final float PX4_FORCE_DISARM_MAGIC = 21196.0f;
    private static final long RESOLUTION_RETRY_INTERVAL_MS = 5_000L;
    private static final long STATUS_TEXT_TTL_MS = 30_000L;
    private static final long SENSOR_STALE_TTL_MS = 5_000L;
    private static final double DEFAULT_SIGNAL_STRENGTH_PCT = 100.0;
    private static final Heartbeat GCS_HEARTBEAT = Heartbeat.builder()
            .type(MavType.MAV_TYPE_GCS)
            .autopilot(MavAutopilot.MAV_AUTOPILOT_INVALID)
            .baseMode(EnumValue.create(0))
            .customMode(0L)
            .systemStatus(MavState.MAV_STATE_ACTIVE)
            .mavlinkVersion(3)
            .build();

    private final MavlinkProperties properties;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final MessageNormalizerService normalizerService;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;
    private final TransactionTemplate transactionTemplate;

    private final ByteArrayOutputStream outboundBuffer = new ByteArrayOutputStream(512);
    private final MavlinkConnection outboundConnection =
            MavlinkConnection.create(InputStream.nullInputStream(), outboundBuffer);
    private final ReentrantLock outboundLock = new ReentrantLock();
    private final ReentrantLock lifecycleLock = new ReentrantLock();
    private volatile ExecutorService dbTaskExecutor = Executors.newVirtualThreadPerTaskExecutor();

    private final Map<Integer, MavlinkPeerState> peersBySysId = new ConcurrentHashMap<>();
    private final Map<String, Integer> deviceIdToSysId = new ConcurrentHashMap<>();
    private final Map<String, PendingMavCommand> pendingCommandsByKey = new ConcurrentHashMap<>();
    private final Map<Integer, MissionUploadState> missionUploadsBySysId = new ConcurrentHashMap<>();
    private final AtomicLong messagesRoutedCount = new AtomicLong();
    private final AtomicLong rxParserCreationCount = new AtomicLong();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Clock clock = Clock.systemUTC();

    private volatile DatagramSocket socket;
    private volatile Thread receiverThread;
    private volatile Consumer<NormalizedTelemetryMessage> telemetryHandler;
    private volatile Consumer<NormalizedCommandAck> ackHandler;

    public MavlinkProtocolAdapter(
            MavlinkProperties properties,
            DeviceRegistrationRepository deviceRegistrationRepository,
            MessageNormalizerService normalizerService) {
        this(properties, deviceRegistrationRepository, normalizerService, null, null);
    }

    @Autowired
    public MavlinkProtocolAdapter(
            MavlinkProperties properties,
            DeviceRegistrationRepository deviceRegistrationRepository,
            MessageNormalizerService normalizerService,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate) {
        this.properties = properties != null ? properties : new MavlinkProperties();
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.normalizerService = normalizerService;
        this.deviceEventPublisher = deviceEventPublisher;
        this.transactionTemplate = transactionTemplate;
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
        lifecycleLock.lock();
        try {
            if (running.get()) {
                return;
            }
            if (dbTaskExecutor.isShutdown()) {
                dbTaskExecutor = Executors.newVirtualThreadPerTaskExecutor();
            }
            DatagramSocket boundSocket = null;
            try {
                boundSocket = new DatagramSocket(port);
                boundSocket.setSoTimeout(1000);
                this.socket = boundSocket;
                this.running.set(true);
                DatagramSocket activeSocket = boundSocket;
                this.receiverThread = Thread.ofVirtual()
                        .name("mavlink-udp-rx")
                        .start(() -> receiveLoop(activeSocket));
                log.info("MAVLink v2 UDP adapter listening on port {} (GCS sysId={}, compId={})",
                        boundSocket.getLocalPort(), properties.getGcsSystemId(), properties.getGcsComponentId());
            } catch (SocketException ex) {
                if (boundSocket != null && !boundSocket.isClosed()) {
                    boundSocket.close();
                }
                log.error("Failed to bind MAVLink UDP port {}: {}", port, ex.getMessage());
            }
        } finally {
            lifecycleLock.unlock();
        }
    }

    @PreDestroy
    public void shutdown() {
        lifecycleLock.lock();
        try {
            running.set(false);
            DatagramSocket activeSocket = this.socket;
            this.socket = null;
            if (activeSocket != null && !activeSocket.isClosed()) {
                activeSocket.close();
            }
            Thread rx = this.receiverThread;
            this.receiverThread = null;
            if (rx != null) {
                rx.interrupt();
            }
            dbTaskExecutor.shutdownNow();
            peersBySysId.clear();
            deviceIdToSysId.clear();
            pendingCommandsByKey.clear();
            missionUploadsBySysId.clear();
        } finally {
            lifecycleLock.unlock();
        }
    }

    public int getBoundPort() {
        DatagramSocket activeSocket = this.socket;
        return activeSocket != null ? activeSocket.getLocalPort() : -1;
    }

    void setClock(Clock clock) {
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    long getRxParserCreationCount() {
        return rxParserCreationCount.get();
    }

    @Override
    public String getProtocolName() {
        return "mavlink";
    }

    @Override
    public boolean isEnabled() {
        return properties.isEnabled() && socket != null && !socket.isClosed();
    }

    @Override
    public boolean isDeviceConnected(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        Integer sysId = deviceIdToSysId.get(deviceId);
        return sysId != null && peersBySysId.containsKey(sysId);
    }

    @Override
    public void disconnectDevice(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return;
        }
        Integer sysId = deviceIdToSysId.remove(deviceId.trim());
        if (sysId != null) {
            peersBySysId.remove(sysId);
            String keyPrefix = sysId + ":";
            pendingCommandsByKey.keySet().removeIf(k -> k.startsWith(keyPrefix));
            missionUploadsBySysId.remove(sysId);
            log.info("Disconnected MAVLink peer sysId={} for device {}", sysId, deviceId);
        }
    }

    @Override
    public Collection<ConnectedAdapterSession> getConnectedSessions() {
        List<ConnectedAdapterSession> sessions = new ArrayList<>();
        for (MavlinkPeerState peer : peersBySysId.values()) {
            if (peer.deviceId != null) {
                sessions.add(new ConnectedAdapterSession(
                        peer.deviceId,
                        peer.deviceIdentifier,
                        peer.droneId,
                        getProtocolName(),
                        peer.endpointString(),
                        peer.connectedAt,
                        peer.lastSeenAt
                ));
            }
        }
        return sessions;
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
        if (command == null || deviceId == null || deviceId.isBlank()) {
            return false;
        }
        MavlinkPeerState peer = findPeerByDeviceId(deviceId);
        if (peer == null || peer.address == null) {
            return false;
        }

        String cmdType = command.commandType() != null
                ? command.commandType().trim().toUpperCase(Locale.ROOT)
                : "";
        JsonNode params = parseParams(command.parametersJson());

        return switch (cmdType) {
            case "TAKEOFF" -> {
                peer.holdingByOperator = false;
                yield sendTakeoff(peer, command, params);
            }
            case "LAND" -> {
                peer.holdingByOperator = false;
                yield sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_NAV_LAND,
                        0f, 0f, 0f, Float.NaN, Float.NaN, Float.NaN, Float.NaN);
            }
            case "RTL", "RTH" -> handleRtlCommand(peer, command, params);
            case "HOVER", "PAUSE" -> {
                peer.holdingByOperator = true;
                yield sendSetModeCommand(peer, command, true);
            }
            case "RESUME" -> handleResumeCommand(peer, command);
            case "GOTO" -> handleGotoCommand(peer, command, params);
            case "SET_ALTITUDE", "CLIMB", "DESCEND" -> handleSetAltitudeCommand(peer, command, cmdType, params);
            case "EMERGENCY_STOP" -> {
                peer.holdingByOperator = false;
                yield sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_COMPONENT_ARM_DISARM,
                        0f, PX4_FORCE_DISARM_MAGIC, 0f, 0f, 0f, 0f, 0f);
            }
            case "SET_HOME" -> sendSetHome(peer, command, params);
            case "CONFIGURE" -> sendConfigureSpeed(peer, command, params);
            case "UPDATE_MISSION" -> handleUpdateMissionCommand(peer, command, params);
            default -> {
                log.warn("Unsupported MAVLink command type '{}' for device {}", cmdType, deviceId);
                yield false;
            }
        };
    }

    @Override
    public void pushTelemetryRate(String deviceId, double rateHz, long intervalMs) {
        MavlinkPeerState peer = findPeerByDeviceId(deviceId);
        if (peer == null || peer.address == null) {
            return;
        }
        float intervalUs = intervalMs > 0
                ? intervalMs * 1000.0f
                : (rateHz > 0 ? (float) (1_000_000.0 / rateHz) : 1_000_000.0f);
        try {
            sendMavlink2(peer.address, CommandLong.builder()
                    .targetSystem(peer.systemId)
                    .targetComponent(peer.componentId)
                    .command(MavCmd.MAV_CMD_SET_MESSAGE_INTERVAL)
                    .confirmation(0)
                    .param1(33.0f)
                    .param2(intervalUs)
                    .build());
            sendMavlink2(peer.address, CommandLong.builder()
                    .targetSystem(peer.systemId)
                    .targetComponent(peer.componentId)
                    .command(MavCmd.MAV_CMD_SET_MESSAGE_INTERVAL)
                    .confirmation(0)
                    .param1(30.0f)
                    .param2(intervalUs)
                    .build());
        } catch (IOException ex) {
            log.debug("Failed to push MAVLink telemetry interval to sysId={}: {}", peer.systemId, ex.getMessage());
        }
    }

    @Override
    public boolean uploadFlightMission(String deviceId, List<double[]> waypointsLatLonAlt) {
        MavlinkPeerState peer = findPeerByDeviceId(deviceId);
        if (peer == null || peer.address == null || waypointsLatLonAlt == null || waypointsLatLonAlt.isEmpty()) {
            return false;
        }
        List<double[]> snapshot = copyWaypoints(waypointsLatLonAlt);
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
        sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_SET_HOME,
                0f, 0f, 0f, 0f,
                (float) peer.departureHomeLat, (float) peer.departureHomeLon, (float) groundMsl);
        return startMissionUpload(peer, snapshot, null, true, false);
    }

    @Override
    public void clearFlightMission(String deviceId) {
        MavlinkPeerState peer = findPeerByDeviceId(deviceId);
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
        peer.cruiseSpeedMs = PX4_DEFAULT_CRUISE_SPEED_MS;
    }

    @Scheduled(fixedRate = 1000)
    public void sendGcsHeartbeats() {
        DatagramSocket activeSocket = this.socket;
        if (!isEnabled() || activeSocket == null || activeSocket.isClosed() || peersBySysId.isEmpty()) {
            return;
        }
        byte[] frame;
        try {
            frame = serializeMavlink2(GCS_HEARTBEAT);
        } catch (IOException ex) {
            log.debug("Failed to serialize GCS heartbeat: {}", ex.getMessage());
            return;
        }
        for (MavlinkPeerState peer : peersBySysId.values()) {
            SocketAddress target = peer.address;
            if (target != null) {
                try {
                    activeSocket.send(new DatagramPacket(frame, frame.length, target));
                } catch (IOException ex) {
                    log.debug("Failed to send GCS heartbeat to {}: {}", peer.endpointString(), ex.getMessage());
                }
            }
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void sweepStalePeers() {
        Instant cutoff = clock.instant().minusSeconds(Math.max(5, properties.getPeerTimeoutSeconds()));
        List<MavlinkPeerState> expired = new ArrayList<>();
        for (MavlinkPeerState peer : peersBySysId.values()) {
            if (peer.lastSeenInstant.isBefore(cutoff)) {
                expired.add(peer);
            }
        }
        for (MavlinkPeerState peer : expired) {
            peersBySysId.remove(peer.systemId);
            missionUploadsBySysId.remove(peer.systemId);
            String cmdPrefix = peer.systemId + ":";
            pendingCommandsByKey.keySet().removeIf(k -> k.startsWith(cmdPrefix));
            if (peer.deviceId != null) {
                deviceIdToSysId.remove(peer.deviceId, peer.systemId);
                markDeviceOffline(peer.deviceId);
            }
            log.info("MAVLink peer sysId={} ({}) timed out after {}s without HEARTBEAT",
                    peer.systemId, peer.endpointString(), properties.getPeerTimeoutSeconds());
        }
    }

    private void receiveLoop(DatagramSocket activeSocket) {
        byte[] buffer = new byte[UDP_BUFFER_SIZE];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        ResettableByteArrayInputStream rxStream = new ResettableByteArrayInputStream();
        MavlinkConnection rxConn = createRxConnection(rxStream);
        while (running.get() && !activeSocket.isClosed()) {
            try {
                packet.setLength(buffer.length);
                activeSocket.receive(packet);
                rxConn = handleDatagram(rxConn, rxStream, packet.getData(), packet.getLength(), packet.getSocketAddress());
            } catch (SocketTimeoutException ignored) {
            } catch (SocketException ex) {
                if (running.get()) {
                    log.warn("MAVLink UDP socket error: {}", ex.getMessage());
                }
                break;
            } catch (Exception ex) {
                log.warn("Unexpected error processing MAVLink datagram: {}", ex.getMessage());
            }
        }
    }

    private MavlinkConnection createRxConnection(ResettableByteArrayInputStream rxStream) {
        rxParserCreationCount.incrementAndGet();
        return MavlinkConnection.create(rxStream, OutputStream.nullOutputStream());
    }

    private MavlinkConnection handleDatagram(
            MavlinkConnection rxConn,
            ResettableByteArrayInputStream rxStream,
            byte[] data,
            int length,
            SocketAddress senderAddress) {
        if (length <= 0) {
            return rxConn;
        }
        rxStream.reset(data, length);
        Instant nowInstant = clock.instant();
        long nowMs = nowInstant.toEpochMilli();
        ZonedDateTime nowUtc = ZonedDateTime.ofInstant(nowInstant, ZoneOffset.UTC);

        MavlinkPeerState peerToResolve = null;
        boolean resolveForceLog = false;
        MavlinkPeerState peerToUpdateSocket = null;
        MavlinkConnection activeConn = rxConn;
        while (true) {
            try {
                MavlinkMessage<?> msg = activeConn.next();
                if (msg == null) {
                    break;
                }
                PeerDbAction action = processMavlinkMessage(msg, senderAddress, nowInstant, nowMs, nowUtc);
                if (action != null) {
                    if (action.needsResolve()) {
                        if (peerToResolve != null && peerToResolve != action.peer()) {
                            scheduleDeviceResolution(peerToResolve, resolveForceLog);
                            resolveForceLog = false;
                        }
                        peerToResolve = action.peer();
                        resolveForceLog = resolveForceLog || action.forceLog();
                    } else if (action.needsSocketUpdate()) {
                        if (peerToUpdateSocket != null && peerToUpdateSocket != action.peer()) {
                            scheduleSocketUpdate(peerToUpdateSocket);
                        }
                        peerToUpdateSocket = action.peer();
                    }
                }
            } catch (EOFException eof) {
                break;
            } catch (IOException ex) {
                log.debug("Malformed MAVLink packet from {}: {}", senderAddress, ex.getMessage());
                activeConn = createRxConnection(rxStream);
                break;
            }
        }
        if (peerToResolve != null) {
            scheduleDeviceResolution(peerToResolve, resolveForceLog);
        }
        if (peerToUpdateSocket != null && peerToUpdateSocket != peerToResolve) {
            scheduleSocketUpdate(peerToUpdateSocket);
        }
        return activeConn;
    }

    private PeerDbAction processMavlinkMessage(
            MavlinkMessage<?> msg,
            SocketAddress senderAddress,
            Instant nowInstant,
            long nowMs,
            ZonedDateTime nowUtc) {
        Object payload = msg.getPayload();
        if (payload instanceof Heartbeat hb
                && hb.type() != null
                && hb.type().entry() == MavType.MAV_TYPE_GCS) {
            return null;
        }
        int sysId = msg.getOriginSystemId();
        int compId = msg.getOriginComponentId();
        if (sysId <= 0 || sysId == properties.getGcsSystemId()) {
            return null;
        }

        MavlinkPeerState peer = peersBySysId.computeIfAbsent(sysId, id -> new MavlinkPeerState(id, nowInstant, nowUtc));
        boolean endpointChanged = !Objects.equals(peer.address, senderAddress);
        peer.address = senderAddress;
        if (compId > 0) {
            peer.componentId = compId;
        }
        peer.lastSeenInstant = nowInstant;
        peer.lastSeenAt = nowUtc;

        PeerDbAction deferredAction = null;
        if (peer.deviceId == null) {
            deferredAction = new PeerDbAction(peer, true, endpointChanged, false);
        } else if (endpointChanged) {
            deferredAction = new PeerDbAction(peer, false, false, true);
        }

        if (payload instanceof Heartbeat hb) {
            handleHeartbeat(peer, hb);
        } else if (payload instanceof GlobalPositionInt pos) {
            handleGlobalPositionInt(peer, pos, nowMs, nowUtc);
        } else if (payload instanceof Attitude att) {
            peer.rollDeg = Math.toDegrees(att.roll());
            peer.pitchDeg = Math.toDegrees(att.pitch());
            double yawDeg = Math.toDegrees(att.yaw());
            peer.yawDeg = yawDeg < 0 ? yawDeg + 360.0 : yawDeg;
            peer.attitudeUpdatedAtMs = nowMs;
        } else if (payload instanceof SysStatus sys) {
            if (sys.voltageBattery() > 0 && sys.voltageBattery() != 65535) {
                peer.batteryVoltage = sys.voltageBattery() / 1000.0;
                peer.batteryVoltageUpdatedAtMs = nowMs;
            }
            if (sys.batteryRemaining() >= 0 && sys.batteryRemaining() <= 100) {
                peer.batteryPercentage = (double) sys.batteryRemaining();
                peer.batteryPctUpdatedAtMs = nowMs;
            }
            if (sys.currentBattery() >= 0) {
                peer.batteryDischargeRate = sys.currentBattery() / 100.0;
                peer.batteryDischargeUpdatedAtMs = nowMs;
            }
        } else if (payload instanceof BatteryStatus bat) {
            // Isolate primary propulsion battery pack (id == 0) so auxiliary/payload packs do not overwrite SoC.
            if (bat.id() == 0) {
                if (bat.batteryRemaining() >= 0 && bat.batteryRemaining() <= 100) {
                    peer.batteryPercentage = (double) bat.batteryRemaining();
                    peer.batteryPctUpdatedAtMs = nowMs;
                }
                if (bat.temperature() != Short.MAX_VALUE) {
                    peer.batteryTemperature = bat.temperature() / 100.0;
                    peer.batteryTempUpdatedAtMs = nowMs;
                }
            }
        } else if (payload instanceof GpsRawInt gps) {
            boolean updated = false;
            if (gps.satellitesVisible() != 255) {
                peer.gpsSatellites = gps.satellitesVisible();
                updated = true;
            }
            if (gps.eph() != 65535) {
                peer.gpsHdop = gps.eph() / 100.0;
                updated = true;
            }
            if (updated) {
                peer.gpsUpdatedAtMs = nowMs;
            }
        } else if (payload instanceof RadioStatus radio) {
            int rssi = radio.rssi();
            if (rssi >= 0 && rssi <= 254) {
                peer.signalStrength = Math.max(0.0, Math.min(100.0, (rssi / 254.0) * 100.0));
                peer.radioUpdatedAtMs = nowMs;
            }
        } else if (payload instanceof VfrHud hud) {
            peer.fallbackSpeed = (double) hud.groundspeed();
            peer.fallbackHeading = (double) hud.heading();
            peer.fallbackVerticalSpeed = (double) hud.climb();
            peer.vfrHudUpdatedAtMs = nowMs;
        } else if (payload instanceof Statustext st) {
            recordStatusText(peer, st, nowMs);
        } else if (payload instanceof CommandAck ack) {
            handleCommandAck(peer, ack);
        } else if (payload instanceof MissionCurrent missionCurrent) {
            peer.currentMissionSeq = resolveLogicalWaypointIndex(peer, missionCurrent.seq());
        } else if (payload instanceof MissionItemReached itemReached) {
            peer.currentMissionSeq = Math.max(
                    peer.currentMissionSeq,
                    resolveLogicalWaypointIndex(peer, itemReached.seq() + 1));
        } else if (payload instanceof MissionRequestInt reqInt) {
            handleMissionRequest(peer, reqInt.seq());
        } else if (payload instanceof MissionAck missionAck) {
            handleMissionAck(peer, missionAck);
        } else {
            Integer legacySeq = extractLegacyMissionRequestSeq(payload);
            if (legacySeq != null) {
                handleMissionRequest(peer, legacySeq);
            }
        }
        return deferredAction;
    }

    private void handleHeartbeat(MavlinkPeerState peer, Heartbeat hb) {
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

    private void handleGlobalPositionInt(
            MavlinkPeerState peer,
            GlobalPositionInt pos,
            long nowMs,
            ZonedDateTime nowUtc) {
        double lat = pos.lat() / 1e7;
        double lon = pos.lon() / 1e7;
        double altMsl = pos.alt() / 1000.0;
        double altAgl = pos.relativeAlt() / 1000.0;
        double vx = pos.vx() / 100.0;
        double vy = pos.vy() / 100.0;
        double vz = pos.vz() / 100.0;
        double speed = Math.hypot(vx, vy);

        boolean vfrFresh = isSensorFresh(peer.vfrHudUpdatedAtMs, nowMs);
        Double fallbackSpeed = vfrFresh ? peer.fallbackSpeed : null;
        Double fallbackHeading = vfrFresh ? peer.fallbackHeading : null;
        Double fallbackVerticalSpeed = vfrFresh ? peer.fallbackVerticalSpeed : null;

        double verticalSpeed = (pos.vz() != 0 || fallbackVerticalSpeed == null) ? -vz : fallbackVerticalSpeed;
        Double heading = pos.hdg() != 65535 ? pos.hdg() / 100.0 : fallbackHeading;

        peer.latitude = lat;
        peer.longitude = lon;
        peer.altitudeMsl = altMsl;
        peer.altitudeAgl = altAgl;
        peer.hasPosition = true;

        if (peer.deviceId == null || peer.droneId == null) {
            peer.pendingInitialPosition.set(pos);
            if (peer.deviceId == null || peer.droneId == null) {
                return;
            }
            if (peer.pendingInitialPosition.getAndSet(null) == null) {
                return;
            }
        }

        List<String> warningsCopy;
        List<String> errorsCopy;
        synchronized (peer.statusBuffersLock) {
            pruneExpiredStatuses(peer.warnings, nowMs);
            pruneExpiredStatuses(peer.errors, nowMs);
            warningsCopy = extractStatusTexts(peer.warnings);
            errorsCopy = extractStatusTexts(peer.errors);
        }

        boolean attitudeFresh = isSensorFresh(peer.attitudeUpdatedAtMs, nowMs);
        Double pitchDeg = attitudeFresh ? peer.pitchDeg : null;
        Double rollDeg = attitudeFresh ? peer.rollDeg : null;
        Double yawDeg = attitudeFresh && peer.yawDeg != null ? peer.yawDeg : heading;

        Double batteryPct = isSensorFresh(peer.batteryPctUpdatedAtMs, nowMs) ? peer.batteryPercentage : null;
        Double batteryVoltage = isSensorFresh(peer.batteryVoltageUpdatedAtMs, nowMs) ? peer.batteryVoltage : null;
        Double batteryTemp = isSensorFresh(peer.batteryTempUpdatedAtMs, nowMs) ? peer.batteryTemperature : null;
        Double batteryDischarge = isSensorFresh(peer.batteryDischargeUpdatedAtMs, nowMs) ? peer.batteryDischargeRate : null;

        boolean gpsFresh = isSensorFresh(peer.gpsUpdatedAtMs, nowMs);
        Double gpsHdop = gpsFresh ? peer.gpsHdop : null;
        Integer gpsSatellites = gpsFresh ? peer.gpsSatellites : null;

        Double signalStrength;
        if (peer.radioUpdatedAtMs == 0L) {
            signalStrength = DEFAULT_SIGNAL_STRENGTH_PCT;
        } else if (isSensorFresh(peer.radioUpdatedAtMs, nowMs)) {
            signalStrength = peer.signalStrength;
        } else {
            signalStrength = null;
        }

        NormalizedTelemetryMessage normalized = new NormalizedTelemetryMessage(
                peer.deviceId,
                peer.deviceIdentifier,
                peer.droneId,
                getProtocolName(),
                lat,
                lon,
                altMsl,
                altAgl,
                speed > 0 || fallbackSpeed == null ? speed : fallbackSpeed,
                verticalSpeed,
                heading,
                pitchDeg,
                rollDeg,
                yawDeg,
                batteryPct,
                batteryVoltage,
                batteryTemp,
                batteryDischarge,
                signalStrength,
                gpsHdop,
                gpsSatellites,
                peer.flightMode,
                peer.systemStatus,
                peer.armed,
                warningsCopy,
                errorsCopy,
                nowUtc
        );

        messagesRoutedCount.incrementAndGet();
        Consumer<NormalizedTelemetryMessage> handler = this.telemetryHandler;
        if (handler != null) {
            handler.accept(normalized);
        }
    }

    private void recordStatusText(MavlinkPeerState peer, Statustext st, long nowMs) {
        String text = st.text() != null ? st.text().replace("\0", "").trim() : "";
        if (text.isBlank()) {
            return;
        }
        int sev = st.severity() != null ? st.severity().value() : 6;
        synchronized (peer.statusBuffersLock) {
            if (sev <= 3) {
                pruneExpiredStatuses(peer.errors, nowMs);
                pushBounded(peer.errors, new TimestampedStatus(text, nowMs), 5);
            } else if (sev == 4) {
                pruneExpiredStatuses(peer.warnings, nowMs);
                pushBounded(peer.warnings, new TimestampedStatus(text, nowMs), 5);
            }
        }
    }

    private void handleCommandAck(MavlinkPeerState peer, CommandAck ack) {
        int mavCmdCode = ack.command() != null ? ack.command().value() : -1;
        int mavResultCode = ack.result() != null ? ack.result().value() : MavResult.MAV_RESULT_FAILED.ordinal();
        String key = commandKey(peer.systemId, mavCmdCode);
        PendingMavCommand pending = pendingCommandsByKey.get(key);
        if (pending == null) {
            return;
        }

        String status = normalizerService.normalizeMavResult(mavResultCode);
        if (!"EXECUTING".equals(status)) {
            pendingCommandsByKey.remove(key, pending);
        }
        String resultName = ack.result() != null && ack.result().entry() != null
                ? ack.result().entry().name()
                : "CODE_" + mavResultCode;
        String message = "PX4/MAVLink " + pending.utmCommandType + " -> " + resultName;

        Consumer<NormalizedCommandAck> handler = this.ackHandler;
        if (handler != null) {
            handler.accept(new NormalizedCommandAck(
                    pending.utmCommandId,
                    peer.droneId,
                    peer.deviceId,
                    getProtocolName(),
                    status,
                    message,
                    mavResultCode
            ));
        }
    }

    private boolean sendTakeoff(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        float relAlt = PX4_DEFAULT_TAKEOFF_ALT_M;
        Double requestedAlt = extractDouble(params, "altitude", "alt", "targetAltitude");
        if (requestedAlt != null && requestedAlt > 1.0) {
            relAlt = requestedAlt.floatValue();
        }
        double groundMsl = peer.hasPosition ? (peer.altitudeMsl - peer.altitudeAgl) : 0.0;
        float targetMsl = (float) (groundMsl + relAlt);

        try {
            if (!peer.armed) {
                sendMavlink2(peer.address, CommandLong.builder()
                        .targetSystem(peer.systemId)
                        .targetComponent(peer.componentId)
                        .command(MavCmd.MAV_CMD_COMPONENT_ARM_DISARM)
                        .confirmation(0)
                        .param1(1.0f)
                        .build());
            }
            return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_NAV_TAKEOFF,
                    Float.NaN, 0f, 0f, Float.NaN, Float.NaN, Float.NaN, targetMsl);
        } catch (IOException ex) {
            log.warn("Failed to send MAVLink TAKEOFF to sysId={}: {}", peer.systemId, ex.getMessage());
            return false;
        }
    }

    private boolean handleResumeCommand(MavlinkPeerState peer, OutboundDroneCommand command) {
        peer.holdingByOperator = false;
        List<double[]> original = peer.originalMissionWaypoints;
        if (peer.missionModifiedByCommand && original != null && !original.isEmpty()) {
            List<double[]> rejoined = selectForwardRejoinWaypoints(peer, original);
            if (!rejoined.isEmpty()) {
                peer.missionModifiedByCommand = false;
                return startMissionUpload(peer, rejoined, command.commandId(), true, true);
            }
        }
        peer.missionModifiedByCommand = false;
        return sendSetModeCommand(peer, command, false);
    }

    private boolean sendSetModeCommand(MavlinkPeerState peer, OutboundDroneCommand command, boolean loiterMode) {
        if (!loiterMode) {
            sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_CHANGE_SPEED,
                    1.0f, peer.cruiseSpeedMs, -1.0f, 0f, 0f, 0f, 0f);
        }
        if (peer.autopilotType == MessageNormalizerService.MAV_AUTOPILOT_ARDUPILOTMEGA) {
            float arduMode = loiterMode ? 5.0f : 3.0f;
            return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_MODE,
                    1.0f, arduMode, 0f, 0f, 0f, 0f, 0f);
        }
        float subMode = loiterMode ? 3.0f : 4.0f;
        return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_MODE,
                1.0f, 4.0f, subMode, 0f, 0f, 0f, 0f);
    }

    private boolean handleGotoCommand(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        Double lat = extractDouble(params, "latitude", "lat");
        Double lon = extractDouble(params, "longitude", "lon", "lng");
        if (lat == null || lon == null) {
            log.warn("MAVLink GOTO command {} missing latitude/longitude", command.commandId());
            return false;
        }
        peer.holdingByOperator = false;
        peer.missionModifiedByCommand = true;

        Double reqAltAgl = extractDouble(params, "altitude", "alt", "targetAltitude", "targetAltitudeM");
        String targetHubId = extractString(params, "targetHubId");
        if (targetHubId != null && !targetHubId.isBlank()) {
            double requestedAlt = reqAltAgl != null && reqAltAgl > 10.0 ? reqAltAgl : 50.0;
            double currentAgl = peer.hasPosition ? peer.altitudeAgl : 0.0;
            double safeAlt = Math.max(currentAgl, Math.max(requestedAlt, 40.0));
            List<double[]> explicitWaypoints = extractCommandWaypoints(params, safeAlt);
            List<double[]> divertWaypoints = explicitWaypoints.size() >= 2
                    ? normalizeExplicitPadWaypoints(explicitWaypoints, lat, lon, safeAlt)
                    : buildTwoPhasePadWaypoints(peer, lat, lon, safeAlt);
            log.info("Executing MAVLink Hub Divert mission to hub '{}' [{}, {}] ({} wps) for sysId={}",
                    targetHubId.trim(), lat, lon, divertWaypoints.size(), peer.systemId);
            return startMissionUpload(peer, divertWaypoints, command.commandId(), true, true);
        }

        double groundMsl = peer.hasPosition ? (peer.altitudeMsl - peer.altitudeAgl) : 0.0;
        float targetMsl = reqAltAgl != null
                ? (float) (groundMsl + reqAltAgl)
                : (peer.hasPosition ? (float) peer.altitudeMsl : 50.0f);
        Double reqSpeed = extractDouble(params, "speed", "targetSpeedMps");
        float speed = reqSpeed != null && reqSpeed > 0 ? reqSpeed.floatValue() : -1.0f;

        return sendRepositionCommandInt(peer, command, lat, lon, targetMsl, speed);
    }

    private boolean handleRtlCommand(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        peer.holdingByOperator = false;
        peer.missionModifiedByCommand = true;

        Double homeLat = extractDouble(params, "latitude", "lat");
        Double homeLon = extractDouble(params, "longitude", "lon", "lng");
        if (homeLat == null || homeLon == null) {
            if (peer.hasDepartureHome) {
                homeLat = peer.departureHomeLat;
                homeLon = peer.departureHomeLon;
            } else if (peer.originalMissionWaypoints != null && !peer.originalMissionWaypoints.isEmpty()) {
                homeLat = peer.originalMissionWaypoints.getFirst()[0];
                homeLon = peer.originalMissionWaypoints.getFirst()[1];
            }
        }

        Double reqAltAgl = extractDouble(params, "altitude", "alt", "targetAltitude", "targetAltitudeM");
        double fallbackAlt = reqAltAgl != null && reqAltAgl > 10.0 ? reqAltAgl : 60.0;
        double currentAgl = peer.hasPosition ? peer.altitudeAgl : 0.0;
        double safeRtlAlt = Math.max(20.0, Math.min(400.0, Math.max(currentAgl, Math.max(fallbackAlt, 40.0))));

        List<double[]> explicitWaypoints = extractCommandWaypoints(params, safeRtlAlt);
        if (explicitWaypoints.size() >= 2) {
            double[] lastExplicit = explicitWaypoints.getLast();
            double resolvedHomeLat = homeLat != null ? homeLat : lastExplicit[0];
            double resolvedHomeLon = homeLon != null ? homeLon : lastExplicit[1];
            double groundMsl = peer.hasPosition ? (peer.altitudeMsl - peer.altitudeAgl) : 0.0;
            sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_SET_HOME,
                    0f, 0f, 0f, 0f,
                    (float) resolvedHomeLat, (float) resolvedHomeLon, (float) groundMsl);
            List<double[]> rtlWaypoints = normalizeExplicitPadWaypoints(
                    explicitWaypoints, resolvedHomeLat, resolvedHomeLon, safeRtlAlt);
            log.info("Executing MAVLink commanded RTH corridor ({} wps) toward [{}, {}] for sysId={}",
                    rtlWaypoints.size(), resolvedHomeLat, resolvedHomeLon, peer.systemId);
            return startMissionUpload(peer, rtlWaypoints, command.commandId(), true, true);
        }

        if (homeLat == null || homeLon == null) {
            return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_NAV_RETURN_TO_LAUNCH,
                    0f, 0f, 0f, 0f, 0f, 0f, 0f);
        }

        double groundMsl = peer.hasPosition ? (peer.altitudeMsl - peer.altitudeAgl) : 0.0;
        sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_SET_HOME,
                0f, 0f, 0f, 0f,
                homeLat.floatValue(), homeLon.floatValue(), (float) groundMsl);

        List<double[]> rtlWaypoints = buildBacktrackMavlinkWaypoints(peer, homeLat, homeLon, safeRtlAlt);
        log.info("Executing MAVLink Departure-Hub RTH mission ({} wps) toward [{}, {}] at {}m AGL -> LAND for sysId={}",
                rtlWaypoints.size(), homeLat, homeLon, Math.round(safeRtlAlt), peer.systemId);
        return startMissionUpload(peer, rtlWaypoints, command.commandId(), true, true);
    }

    private List<double[]> extractCommandWaypoints(JsonNode params, double fallbackAlt) {
        if (params == null || !params.has("waypoints") || !params.get("waypoints").isArray()) {
            return List.of();
        }
        List<double[]> result = new ArrayList<>();
        for (JsonNode wp : params.get("waypoints")) {
            if (wp == null) {
                continue;
            }
            if (wp.isArray() && wp.size() >= 2 && wp.get(0).isNumber() && wp.get(1).isNumber()) {
                double lon = wp.get(0).asDouble();
                double lat = wp.get(1).asDouble();
                double alt = wp.size() >= 3 && wp.get(2).isNumber() ? Math.max(0.0, wp.get(2).asDouble()) : fallbackAlt;
                result.add(new double[]{lat, lon, alt});
            } else if (wp.isObject()) {
                Double lat = extractDouble(wp, "latitude", "lat");
                Double lon = extractDouble(wp, "longitude", "lon", "lng");
                Double alt = extractDouble(wp, "altitude", "alt");
                if (lat != null && lon != null) {
                    result.add(new double[]{lat, lon, alt != null ? Math.max(0.0, alt) : fallbackAlt});
                }
            }
        }
        return result;
    }

    private List<double[]> normalizeExplicitPadWaypoints(
            List<double[]> explicitWaypoints,
            double padLat,
            double padLon,
            double safeAlt) {
        List<double[]> result = new ArrayList<>(explicitWaypoints.size() + 2);
        for (double[] wp : explicitWaypoints) {
            result.add(new double[]{wp[0], wp[1], wp.length >= 3 ? Math.max(0.0, wp[2]) : safeAlt});
        }
        double[] last = result.getLast();
        boolean endsAtTouchdown = last[2] <= 2.0
                && horizontalDistanceMeters(last[0], last[1], padLat, padLon) <= 30.0;
        if (!endsAtTouchdown) {
            double approachAlt = last[2] > 21.0 ? last[2] : safeAlt;
            double safeHoverAlt = Math.min(20.0, approachAlt);
            double horizM = horizontalDistanceMeters(last[0], last[1], padLat, padLon);
            if (horizM >= 80.0 && approachAlt > safeHoverAlt + 0.5) {
                double desiredSlantM = (approachAlt - safeHoverAlt) / 0.3;
                if (horizM > desiredSlantM + 5.0) {
                    double frac = desiredSlantM / horizM;
                    result.add(new double[]{
                            padLat + frac * (last[0] - padLat),
                            padLon + frac * (last[1] - padLon),
                            approachAlt
                    });
                }
            } else if (horizM > 2.0) {
                result.add(new double[]{padLat, padLon, approachAlt});
            }
            result.add(new double[]{padLat, padLon, safeHoverAlt});
            result.add(new double[]{padLat, padLon, 0.0});
        }
        return result;
    }

    private List<double[]> buildBacktrackMavlinkWaypoints(
            MavlinkPeerState peer,
            double homeLat,
            double homeLon,
            double safeRtlAlt) {
        List<double[]> original = peer.originalMissionWaypoints;
        boolean hasBacktrack = peer.hasPosition
                && original != null
                && original.size() >= 3
                && horizontalDistanceMeters(homeLat, homeLon, original.getFirst()[0], original.getFirst()[1]) <= 50.0;
        if (!hasBacktrack) {
            return buildTwoPhasePadWaypoints(peer, homeLat, homeLon, safeRtlAlt);
        }

        int bestSegIdx = -1;
        double bestSegDistSq = Double.MAX_VALUE;
        double metersPerDegLon = 111_320.0 * Math.max(0.1, Math.cos(Math.toRadians(peer.latitude)));
        for (int i = 0; i < original.size() - 1; i++) {
            double[] a = original.get(i);
            double[] b = original.get(i + 1);
            double segDx = (b[1] - a[1]) * metersPerDegLon;
            double segDy = (b[0] - a[0]) * 111_320.0;
            if (segDx * segDx + segDy * segDy <= 4.0) {
                continue;
            }
            double dSq = pointToSegmentDistanceSqMeters(
                    peer.latitude, peer.longitude, a[0], a[1], b[0], b[1], metersPerDegLon);
            if (dSq < bestSegDistSq) {
                bestSegDistSq = dSq;
                bestSegIdx = i;
            }
        }

        List<double[]> path = new ArrayList<>();
        double prevLat = peer.latitude;
        double prevLon = peer.longitude;
        double approachAlt = safeRtlAlt;
        int maxPassed = bestSegIdx >= 0 ? bestSegIdx : original.size() - 2;
        for (int i = maxPassed; i >= 1; i--) {
            double[] wp = original.get(i);
            double distFromCur = horizontalDistanceMeters(peer.latitude, peer.longitude, wp[0], wp[1]);
            double distFromHome = horizontalDistanceMeters(wp[0], wp[1], homeLat, homeLon);
            if (distFromCur > 5.0 && distFromHome > 25.0
                    && horizontalDistanceMeters(prevLat, prevLon, wp[0], wp[1]) > 5.0) {
                double legAlt = wp.length >= 3 && wp[2] > 20.0 ? Math.max(wp[2], safeRtlAlt) : safeRtlAlt;
                path.add(new double[]{wp[0], wp[1], legAlt});
                prevLat = wp[0];
                prevLon = wp[1];
                approachAlt = legAlt;
            }
        }

        double safeHoverAlt = Math.min(20.0, approachAlt);
        double horizM = horizontalDistanceMeters(prevLat, prevLon, homeLat, homeLon);
        if (horizM >= 80.0 && approachAlt > safeHoverAlt + 0.5) {
            double desiredSlantM = (approachAlt - safeHoverAlt) / 0.3;
            if (horizM > desiredSlantM + 5.0) {
                double frac = desiredSlantM / horizM;
                path.add(new double[]{
                        homeLat + frac * (prevLat - homeLat),
                        homeLon + frac * (prevLon - homeLon),
                        approachAlt
                });
            }
        } else if (horizM > 2.0) {
            path.add(new double[]{homeLat, homeLon, approachAlt});
        }
        path.add(new double[]{homeLat, homeLon, safeHoverAlt});
        path.add(new double[]{homeLat, homeLon, 0.0});
        return path;
    }

    private List<double[]> buildTwoPhasePadWaypoints(
            MavlinkPeerState peer,
            double padLat,
            double padLon,
            double safeAlt) {
        double safeHoverAlt = Math.min(20.0, safeAlt);
        List<double[]> waypoints = new ArrayList<>(4);
        if (peer.hasPosition) {
            double horizM = horizontalDistanceMeters(peer.latitude, peer.longitude, padLat, padLon);
            if (horizM >= 80.0 && safeAlt > safeHoverAlt + 0.5) {
                double desiredSlantM = (safeAlt - safeHoverAlt) / 0.3;
                if (horizM > desiredSlantM + 5.0) {
                    double frac = desiredSlantM / horizM;
                    waypoints.add(new double[]{
                            padLat + frac * (peer.latitude - padLat),
                            padLon + frac * (peer.longitude - padLon),
                            safeAlt
                    });
                }
            } else if (horizM > 2.0) {
                waypoints.add(new double[]{padLat, padLon, safeAlt});
            }
        } else {
            waypoints.add(new double[]{padLat, padLon, safeAlt});
        }
        waypoints.add(new double[]{padLat, padLon, safeHoverAlt});
        waypoints.add(new double[]{padLat, padLon, 0.0});
        return waypoints;
    }

    private boolean handleSetAltitudeCommand(
            MavlinkPeerState peer,
            OutboundDroneCommand command,
            String cmdType,
            JsonNode params) {
        Double reqAltAgl = extractDouble(params, "targetAltitude", "targetAltitudeM", "altitude", "alt");
        if (reqAltAgl == null) {
            double fallbackBaseAgl = peer.hasPosition ? peer.altitudeAgl : 50.0;
            if ("CLIMB".equals(cmdType)) {
                reqAltAgl = Math.min(150.0, fallbackBaseAgl + 30.0);
            } else if ("DESCEND".equals(cmdType)) {
                reqAltAgl = Math.max(25.0, fallbackBaseAgl - 30.0);
            } else {
                return false;
            }
        }
        double clampedAlt = Math.max(10.0, Math.min(500.0, reqAltAgl));

        List<double[]> active = peer.activeMissionWaypoints;
        boolean hasActiveMission = active != null && !active.isEmpty();
        if (!peer.holdingByOperator && hasActiveMission && (peer.armed || peer.altitudeAgl >= 2.0)) {
            List<double[]> updatedRemaining = buildRemainingAltitudeAdjustedWaypoints(peer, active, clampedAlt);
            if (!updatedRemaining.isEmpty()) {
                peer.missionModifiedByCommand = true;
                log.info("Updating MAVLink remaining mission ({} wps) altitude to {}m AGL for sysId={}",
                        updatedRemaining.size(), Math.round(clampedAlt), peer.systemId);
                return startMissionUpload(peer, updatedRemaining, command.commandId(), true, true);
            }
        }

        if (!peer.hasPosition) {
            log.warn("Cannot send SET_ALTITUDE to sysId={}: position not yet known", peer.systemId);
            return false;
        }
        double groundMsl = peer.altitudeMsl - peer.altitudeAgl;
        float targetMsl = (float) (groundMsl + clampedAlt);
        return sendRepositionCommandInt(peer, command, peer.latitude, peer.longitude, targetMsl, -1.0f);
    }

    private boolean sendRepositionCommandInt(
            MavlinkPeerState peer,
            OutboundDroneCommand command,
            double lat,
            double lon,
            float targetAltMsl,
            float speed) {
        int mavCmdCode = EnumValue.of(MavCmd.MAV_CMD_DO_REPOSITION).value();
        pendingCommandsByKey.put(commandKey(peer.systemId, mavCmdCode),
                new PendingMavCommand(command.commandId(), command.commandType()));
        try {
            CommandInt cmdInt = CommandInt.builder()
                    .targetSystem(peer.systemId)
                    .targetComponent(peer.componentId)
                    .frame(MavFrame.MAV_FRAME_GLOBAL_INT)
                    .command(MavCmd.MAV_CMD_DO_REPOSITION)
                    .current(0)
                    .autocontinue(1)
                    .param1(speed)
                    .param2(1.0f)
                    .param3(0.0f)
                    .param4(Float.NaN)
                    .x((int) Math.round(lat * 1e7))
                    .y((int) Math.round(lon * 1e7))
                    .z(targetAltMsl)
                    .build();
            sendMavlink2(peer.address, cmdInt);
            messagesRoutedCount.incrementAndGet();
            return true;
        } catch (IOException ex) {
            pendingCommandsByKey.remove(commandKey(peer.systemId, mavCmdCode));
            log.warn("Failed to send MAVLink COMMAND_INT DO_REPOSITION to sysId={}: {}", peer.systemId, ex.getMessage());
            return false;
        }
    }

    private boolean sendSetHome(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        Double lat = extractDouble(params, "latitude", "lat");
        Double lon = extractDouble(params, "longitude", "lon", "lng");
        Double alt = extractDouble(params, "altitude", "alt");
        if (lat == null || lon == null) {
            return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_HOME,
                    1f, 0f, 0f, 0f, 0f, 0f, 0f);
        }
        return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_HOME,
                0f, 0f, 0f, 0f, lat.floatValue(), lon.floatValue(), alt != null ? alt.floatValue() : 0f);
    }

    private boolean sendConfigureSpeed(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        Double speed = extractDouble(params, "targetSpeedMps", "cruiseSpeedMs", "cruiseSpeed", "speed", "targetSpeed");
        float targetSpeed = speed != null && speed > 0
                ? (float) Math.max(2.0, Math.min(30.0, speed))
                : PX4_DEFAULT_CRUISE_SPEED_MS;
        peer.cruiseSpeedMs = targetSpeed;
        return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_CHANGE_SPEED,
                1.0f, targetSpeed, -1.0f, 0f, 0f, 0f, 0f);
    }

    private boolean handleUpdateMissionCommand(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        if (params == null || !params.has("waypoints") || !params.get("waypoints").isArray()) {
            return false;
        }
        List<double[]> waypoints = new ArrayList<>();
        for (JsonNode wp : params.get("waypoints")) {
            Double lat = extractDouble(wp, "latitude", "lat");
            Double lon = extractDouble(wp, "longitude", "lon", "lng");
            Double alt = extractDouble(wp, "altitude", "alt");
            if (lat != null && lon != null) {
                waypoints.add(new double[]{lat, lon, alt != null ? alt : 50.0});
            }
        }
        if (waypoints.isEmpty()) {
            return false;
        }
        List<double[]> snapshot = copyWaypoints(waypoints);
        peer.originalMissionWaypoints = snapshot;
        peer.missionModifiedByCommand = false;
        peer.holdingByOperator = false;
        boolean airborneReupload = peer.armed && peer.altitudeAgl >= 2.0;
        return startMissionUpload(peer, snapshot, command.commandId(), true, airborneReupload);
    }

    private boolean startMissionUpload(
            MavlinkPeerState peer,
            List<double[]> waypointsLatLonAlt,
            String utmCommandId,
            boolean autoStartMission,
            boolean airborneReupload) {
        if (peer == null || peer.address == null || waypointsLatLonAlt == null || waypointsLatLonAlt.isEmpty()) {
            return false;
        }
        List<double[]> activeSnapshot = copyWaypoints(waypointsLatLonAlt);
        boolean groundTakeoff = !airborneReupload && (!peer.armed || peer.altitudeAgl < 2.0);
        double cruiseSpeed = Math.max(MIN_APPROACH_SPEED_MS,
                peer.cruiseSpeedMs > 0f ? peer.cruiseSpeedMs : PX4_DEFAULT_CRUISE_SPEED_MS);
        BuiltMissionPlan plan = buildMissionItemsWithApproachDecel(peer, activeSnapshot, groundTakeoff, cruiseSpeed);
        List<MissionItemInt> items = plan.items();

        if (utmCommandId != null) {
            MissionUploadState existing = missionUploadsBySysId.get(peer.systemId);
            if (existing != null
                    && utmCommandId.equals(existing.utmCommandId())
                    && (System.currentTimeMillis() - existing.startedAtMs()) < 4500L) {
                log.debug("MAVLink mission upload already in progress for command {} on sysId={}; skipping duplicate MISSION_COUNT",
                        utmCommandId, peer.systemId);
                return true;
            }
        }
        peer.activeMissionWaypoints = activeSnapshot;
        peer.missionSeqToWaypointIdx = plan.seqToWaypointIdx();
        peer.currentMissionSeq = 0;
        missionUploadsBySysId.put(
                peer.systemId,
                new MissionUploadState(utmCommandId, items, autoStartMission, plan.initialSpeedMs(), System.currentTimeMillis()));
        try {
            sendMavlink2(peer.address, MissionCount.builder()
                    .targetSystem(peer.systemId)
                    .targetComponent(peer.componentId)
                    .count(items.size())
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION)
                    .build());
            messagesRoutedCount.incrementAndGet();
            return true;
        } catch (IOException ex) {
            missionUploadsBySysId.remove(peer.systemId);
            log.warn("Failed to initiate MAVLink mission upload to sysId={}: {}", peer.systemId, ex.getMessage());
            return false;
        }
    }

    /**
     * Builds MAVLink mission items and inserts on-corridor pre-Top-of-Descent (TOD) deceleration points
     * with {@code MAV_CMD_DO_CHANGE_SPEED} whenever a sloped descent leg's Z-rate-limited horizontal
     * speed ({@code MPC_Z_VEL_MAX_DN / slope}) is significantly below cruise speed. PX4's FlightTaskAuto
     * only slows for 2D XY corners and does not look ahead to vertical descent limits on the next leg.
     */
    private BuiltMissionPlan buildMissionItemsWithApproachDecel(
            MavlinkPeerState peer,
            List<double[]> waypoints,
            boolean groundTakeoff,
            double cruiseSpeed) {
        int count = waypoints.size();
        double[] resolvedAlts = new double[count];
        double[] resolvedLats = new double[count];
        double[] resolvedLons = new double[count];
        MavCmd[] navCommands = new MavCmd[count];

        for (int i = 0; i < count; i++) {
            double[] wp = waypoints.get(i);
            double lat = wp[0];
            double lon = wp[1];
            double altRel = wp.length >= 3 ? wp[2] : 50.0;
            MavCmd cmd = MavCmd.MAV_CMD_NAV_WAYPOINT;
            if (i == 0 && groundTakeoff) {
                cmd = MavCmd.MAV_CMD_NAV_TAKEOFF;
                if (altRel < 5.0) {
                    altRel = PX4_DEFAULT_TAKEOFF_ALT_M;
                }
                if (peer.hasPosition && horizontalDistanceMeters(peer.latitude, peer.longitude, lat, lon) <= 150.0) {
                    lat = peer.latitude;
                    lon = peer.longitude;
                }
            } else if (i == count - 1 && altRel <= 2.0) {
                cmd = MavCmd.MAV_CMD_NAV_LAND;
            }
            resolvedLats[i] = lat;
            resolvedLons[i] = lon;
            resolvedAlts[i] = altRel;
            navCommands[i] = cmd;
        }

        double[] legTargetSpeed = new double[Math.max(0, count - 1)];
        for (int k = 0; k < count - 1; k++) {
            legTargetSpeed[k] = computeDescentSafeLegSpeed(
                    resolvedLats[k], resolvedLons[k], resolvedAlts[k],
                    resolvedLats[k + 1], resolvedLons[k + 1], resolvedAlts[k + 1],
                    cruiseSpeed);
        }

        List<MissionItemInt> items = new ArrayList<>(count + 4);
        List<Integer> seqToWaypoint = new ArrayList<>(count + 4);
        double currentSpeed = cruiseSpeed;
        float initialSpeedMs = (float) cruiseSpeed;

        for (int i = 0; i < count; i++) {
            if (i == 0 && count >= 2 && !groundTakeoff && legTargetSpeed[0] < currentSpeed - 0.5) {
                double nextLegSpeed = legTargetSpeed[0];
                double decelLeadM = computeDecelLeadMeters(currentSpeed, nextLegSpeed);
                if (peer.hasPosition) {
                    double distToW0 = horizontalDistanceMeters(
                            peer.latitude, peer.longitude, resolvedLats[0], resolvedLons[0]);
                    if (distToW0 >= decelLeadM + MIN_DECEL_SPLIT_REMAINDER_M) {
                        double frac = (distToW0 - decelLeadM) / distToW0;
                        double decelLat = peer.latitude + (resolvedLats[0] - peer.latitude) * frac;
                        double decelLon = peer.longitude + (resolvedLons[0] - peer.longitude) * frac;
                        items.add(buildNavMissionItem(
                                peer, items.size(), MavCmd.MAV_CMD_NAV_WAYPOINT, 5.0f,
                                decelLat, decelLon, (float) resolvedAlts[0]));
                        seqToWaypoint.add(0);
                        items.add(buildChangeSpeedMissionItem(peer, items.size(), (float) nextLegSpeed));
                        seqToWaypoint.add(0);
                        currentSpeed = nextLegSpeed;
                    } else {
                        initialSpeedMs = (float) nextLegSpeed;
                    }
                } else {
                    initialSpeedMs = (float) nextLegSpeed;
                }
            } else if (i >= 1 && i < count - 1) {
                double nextLegSpeed = legTargetSpeed[i];
                if (nextLegSpeed < currentSpeed - 0.5) {
                    double decelLeadM = computeDecelLeadMeters(currentSpeed, nextLegSpeed);
                    double prevLegHorizM = horizontalDistanceMeters(
                            resolvedLats[i - 1], resolvedLons[i - 1], resolvedLats[i], resolvedLons[i]);
                    if (prevLegHorizM >= decelLeadM + MIN_DECEL_SPLIT_REMAINDER_M) {
                        double frac = (prevLegHorizM - decelLeadM) / prevLegHorizM;
                        double decelLat = resolvedLats[i - 1] + (resolvedLats[i] - resolvedLats[i - 1]) * frac;
                        double decelLon = resolvedLons[i - 1] + (resolvedLons[i] - resolvedLons[i - 1]) * frac;
                        float decelAlt = (float) (resolvedAlts[i - 1] + (resolvedAlts[i] - resolvedAlts[i - 1]) * frac);
                        items.add(buildNavMissionItem(
                                peer, items.size(), MavCmd.MAV_CMD_NAV_WAYPOINT, 5.0f, decelLat, decelLon, decelAlt));
                        seqToWaypoint.add(i);
                    }
                    items.add(buildChangeSpeedMissionItem(peer, items.size(), (float) nextLegSpeed));
                    seqToWaypoint.add(i);
                    currentSpeed = nextLegSpeed;
                }
            }

            boolean isTerminalOrTakeoff = navCommands[i] == MavCmd.MAV_CMD_NAV_TAKEOFF
                    || navCommands[i] == MavCmd.MAV_CMD_NAV_LAND
                    || i == count - 1;
            float acceptRadiusM = isTerminalOrTakeoff ? 2.0f : 5.0f;
            items.add(buildNavMissionItem(
                    peer, items.size(), navCommands[i], acceptRadiusM,
                    resolvedLats[i], resolvedLons[i], (float) resolvedAlts[i]));
            seqToWaypoint.add(i);

            if (i < count - 1) {
                double nextLegSpeed = legTargetSpeed[i];
                if (i == 0 && nextLegSpeed < currentSpeed - 0.5) {
                    items.add(buildChangeSpeedMissionItem(peer, items.size(), (float) nextLegSpeed));
                    seqToWaypoint.add(1);
                    currentSpeed = nextLegSpeed;
                } else if (i >= 1 && nextLegSpeed > currentSpeed + 0.5) {
                    double nextLegHorizM = horizontalDistanceMeters(
                            resolvedLats[i], resolvedLons[i], resolvedLats[i + 1], resolvedLons[i + 1]);
                    if (nextLegHorizM >= MIN_SLOPED_DESCENT_HORIZ_M) {
                        items.add(buildChangeSpeedMissionItem(peer, items.size(), (float) nextLegSpeed));
                        seqToWaypoint.add(i + 1);
                        currentSpeed = nextLegSpeed;
                    }
                }
            }
        }

        int[] seqMap = new int[seqToWaypoint.size()];
        for (int idx = 0; idx < seqToWaypoint.size(); idx++) {
            seqMap[idx] = seqToWaypoint.get(idx);
        }
        return new BuiltMissionPlan(items, seqMap, initialSpeedMs);
    }

    private static double computeDescentSafeLegSpeed(
            double lat1, double lon1, double alt1,
            double lat2, double lon2, double alt2,
            double cruiseSpeed) {
        double dropM = alt1 - alt2;
        if (dropM < MIN_SLOPED_DESCENT_DROP_M) {
            return cruiseSpeed;
        }
        double horizM = horizontalDistanceMeters(lat1, lon1, lat2, lon2);
        if (horizM < MIN_SLOPED_DESCENT_HORIZ_M) {
            return cruiseSpeed;
        }
        double maxGlideHorizontalMs = PX4_DEFAULT_MAX_DESCENT_SPEED_MS * (horizM / dropM);
        double targetApproachMs = Math.max(MIN_APPROACH_SPEED_MS,
                Math.min(cruiseSpeed, maxGlideHorizontalMs * DESCENT_GLIDE_SPEED_MARGIN));
        if (targetApproachMs < cruiseSpeed * DESCENT_SPEED_TRIGGER_RATIO) {
            return Math.round(targetApproachMs * 10.0) / 10.0;
        }
        return cruiseSpeed;
    }

    private static double computeDecelLeadMeters(double fromSpeedMs, double toSpeedMs) {
        double dvSq = Math.max(0.0, fromSpeedMs * fromSpeedMs - toSpeedMs * toSpeedMs);
        double brakingM = dvSq / (2.0 * APPROACH_DECEL_MPS2) + APPROACH_DECEL_SETTLE_M;
        return Math.max(MIN_DECEL_LEAD_M, Math.min(MAX_DECEL_LEAD_M, brakingM));
    }

    private static MissionItemInt buildNavMissionItem(
            MavlinkPeerState peer,
            int seq,
            MavCmd cmd,
            float acceptRadiusM,
            double lat,
            double lon,
            float altRel) {
        return MissionItemInt.builder()
                .targetSystem(peer.systemId)
                .targetComponent(peer.componentId)
                .seq(seq)
                .frame(MavFrame.MAV_FRAME_GLOBAL_RELATIVE_ALT_INT)
                .command(cmd)
                .current(seq == 0 ? 1 : 0)
                .autocontinue(1)
                .param1(0f)
                .param2(acceptRadiusM)
                .param3(0f)
                .param4(Float.NaN)
                .x((int) Math.round(lat * 1e7))
                .y((int) Math.round(lon * 1e7))
                .z(altRel)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION)
                .build();
    }

    private static MissionItemInt buildChangeSpeedMissionItem(
            MavlinkPeerState peer,
            int seq,
            float targetSpeedMs) {
        return MissionItemInt.builder()
                .targetSystem(peer.systemId)
                .targetComponent(peer.componentId)
                .seq(seq)
                .frame(MavFrame.MAV_FRAME_MISSION)
                .command(MavCmd.MAV_CMD_DO_CHANGE_SPEED)
                .current(0)
                .autocontinue(1)
                .param1(1.0f)
                .param2(targetSpeedMs)
                .param3(-1.0f)
                .param4(0.0f)
                .x(0)
                .y(0)
                .z(0.0f)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION)
                .build();
    }

    private static int resolveLogicalWaypointIndex(MavlinkPeerState peer, int missionSeq) {
        int clampedSeq = Math.max(0, missionSeq);
        int[] map = peer.missionSeqToWaypointIdx;
        if (map != null && map.length > 0) {
            return map[Math.min(clampedSeq, map.length - 1)];
        }
        return clampedSeq;
    }

    private void handleMissionRequest(MavlinkPeerState peer, int seq) {
        MissionUploadState upload = missionUploadsBySysId.get(peer.systemId);
        if (upload == null || seq < 0 || seq >= upload.items.size()) {
            return;
        }
        try {
            sendMavlink2(peer.address, upload.items.get(seq));
        } catch (IOException ex) {
            log.warn("Failed to send MissionItemInt seq={} to sysId={}: {}", seq, peer.systemId, ex.getMessage());
        }
    }

    @SuppressWarnings("deprecation")
    private Integer extractLegacyMissionRequestSeq(Object payload) {
        if (payload instanceof io.dronefleet.mavlink.common.MissionRequest req) {
            return req.seq();
        }
        return null;
    }

    private void handleMissionAck(MavlinkPeerState peer, MissionAck ack) {
        MissionUploadState upload = missionUploadsBySysId.remove(peer.systemId);
        int resultCode = ack.type() != null ? ack.type().value() : -1;
        boolean accepted = ack.type() != null && ack.type().entry() == MavMissionResult.MAV_MISSION_ACCEPTED;
        String resultName = ack.type() != null && ack.type().entry() != null
                ? ack.type().entry().name()
                : "CODE_" + resultCode;
        log.info("MAVLink MISSION_ACK from sysId={}: {} (items={})",
                peer.systemId, resultName, upload != null ? upload.items.size() : 0);

        if (accepted && upload != null && upload.autoStartMission) {
            float speedMs = upload.initialSpeedMs() > 0f ? upload.initialSpeedMs() : peer.cruiseSpeedMs;
            sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_CHANGE_SPEED,
                    1.0f, speedMs, -1.0f, 0f, 0f, 0f, 0f);
            if (peer.autopilotType == MessageNormalizerService.MAV_AUTOPILOT_ARDUPILOTMEGA) {
                sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_SET_MODE,
                        1.0f, 3.0f, 0f, 0f, 0f, 0f, 0f);
            } else {
                sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_SET_MODE,
                        1.0f, 4.0f, 4.0f, 0f, 0f, 0f, 0f);
            }
            if (!peer.armed) {
                sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_COMPONENT_ARM_DISARM,
                        1.0f, 0f, 0f, 0f, 0f, 0f, 0f);
            }
            log.info("Auto-started AUTO_MISSION at {} m/s for sysId={}", speedMs, peer.systemId);
        }

        if (upload != null && upload.utmCommandId != null) {
            Consumer<NormalizedCommandAck> handler = this.ackHandler;
            if (handler != null) {
                handler.accept(new NormalizedCommandAck(
                        upload.utmCommandId,
                        peer.droneId,
                        peer.deviceId,
                        getProtocolName(),
                        accepted ? "COMPLETED" : "FAILED",
                        "Mission upload " + resultName,
                        resultCode
                ));
            }
        }
    }

    private void sendFireAndForgetCommandLong(
            MavlinkPeerState peer,
            MavCmd mavCmd,
            float p1, float p2, float p3, float p4, float p5, float p6, float p7) {
        if (peer == null || peer.address == null) {
            return;
        }
        try {
            sendMavlink2(peer.address, CommandLong.builder()
                    .targetSystem(peer.systemId)
                    .targetComponent(peer.componentId)
                    .command(mavCmd)
                    .confirmation(0)
                    .param1(p1)
                    .param2(p2)
                    .param3(p3)
                    .param4(p4)
                    .param5(p5)
                    .param6(p6)
                    .param7(p7)
                    .build());
            messagesRoutedCount.incrementAndGet();
        } catch (IOException ex) {
            log.debug("Failed to send MAVLink CommandLong {} to sysId={}: {}", mavCmd, peer.systemId, ex.getMessage());
        }
    }

    private boolean sendSimpleCommandLong(
            MavlinkPeerState peer,
            OutboundDroneCommand command,
            MavCmd mavCmd,
            float p1, float p2, float p3, float p4, float p5, float p6, float p7) {
        int mavCmdCode = EnumValue.of(mavCmd).value();
        pendingCommandsByKey.put(commandKey(peer.systemId, mavCmdCode),
                new PendingMavCommand(command.commandId(), command.commandType()));
        try {
            CommandLong cmdLong = CommandLong.builder()
                    .targetSystem(peer.systemId)
                    .targetComponent(peer.componentId)
                    .command(mavCmd)
                    .confirmation(0)
                    .param1(p1)
                    .param2(p2)
                    .param3(p3)
                    .param4(p4)
                    .param5(p5)
                    .param6(p6)
                    .param7(p7)
                    .build();
            sendMavlink2(peer.address, cmdLong);
            messagesRoutedCount.incrementAndGet();
            return true;
        } catch (IOException ex) {
            pendingCommandsByKey.remove(commandKey(peer.systemId, mavCmdCode));
            log.warn("Failed to send MAVLink CommandLong {} to sysId={}: {}", mavCmd, peer.systemId, ex.getMessage());
            return false;
        }
    }

    private void sendMavlink2(SocketAddress target, Object payload) throws IOException {
        DatagramSocket activeSocket = this.socket;
        if (activeSocket == null || activeSocket.isClosed() || target == null) {
            throw new IOException("MAVLink UDP socket is not open");
        }
        byte[] frame = serializeMavlink2(payload);
        activeSocket.send(new DatagramPacket(frame, frame.length, target));
    }

    private byte[] serializeMavlink2(Object payload) throws IOException {
        outboundLock.lock();
        try {
            outboundBuffer.reset();
            outboundConnection.send2(properties.getGcsSystemId(), properties.getGcsComponentId(), payload);
            return outboundBuffer.toByteArray();
        } finally {
            outboundLock.unlock();
        }
    }

    private void scheduleDeviceResolution(MavlinkPeerState peer, boolean forceLog) {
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
                    tryResolveDeviceRegistration(peer, forceLog);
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

    private void scheduleSocketUpdate(MavlinkPeerState peer) {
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

    private void tryResolveDeviceRegistration(MavlinkPeerState peer, boolean forceLog) {
        Optional<DeviceRegistration> match = findMatchingDevice(peer.systemId);
        if (match.isPresent()) {
            if (!running.get() || peersBySysId.get(peer.systemId) != peer) {
                return;
            }
            DeviceRegistration reg = match.get();
            peer.deviceIdentifier = reg.getDeviceIdentifier();
            peer.droneId = reg.getDroneId();
            peer.deviceId = reg.getId();
            deviceIdToSysId.put(reg.getId(), peer.systemId);
            GlobalPositionInt pendingPos = peer.pendingInitialPosition.getAndSet(null);
            if (pendingPos != null) {
                Instant nowInstant = clock.instant();
                handleGlobalPositionInt(
                        peer, pendingPos, nowInstant.toEpochMilli(), ZonedDateTime.ofInstant(nowInstant, ZoneOffset.UTC));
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

    private MavlinkPeerState findPeerByDeviceId(String deviceId) {
        Integer sysId = deviceIdToSysId.get(deviceId);
        return sysId != null ? peersBySysId.get(sysId) : null;
    }

    private JsonNode parseParams(String parametersJson) {
        if (parametersJson == null || parametersJson.isBlank()) {
            return null;
        }
        try {
            return CommonJacksonConfig.SHARED_MAPPER.readTree(parametersJson);
        } catch (Exception ex) {
            return null;
        }
    }

    private List<double[]> buildRemainingAltitudeAdjustedWaypoints(
            MavlinkPeerState peer,
            List<double[]> active,
            double targetAltAgl) {
        if (active == null || active.isEmpty()) {
            return List.of();
        }
        int size = active.size();
        int startIdx = Math.min(Math.max(0, peer.currentMissionSeq), size - 1);
        if (startIdx == 0 && size >= 2 && active.get(0)[2] <= 25.0 && peer.hasPosition
                && horizontalDistanceMeters(peer.latitude, peer.longitude, active.get(0)[0], active.get(0)[1]) < 30.0) {
            startIdx = 1;
        }

        boolean hasFinalLand = active.getLast()[2] <= 2.0;
        int landIdx = hasFinalLand ? size - 1 : -1;
        boolean hasPadApproach = hasFinalLand && size >= 2 && active.get(size - 2)[2] <= 25.0
                && horizontalDistanceMeters(active.get(size - 2)[0], active.get(size - 2)[1],
                        active.getLast()[0], active.getLast()[1]) <= 5.0;
        int approachIdx = hasPadApproach ? size - 2 : -1;

        List<double[]> updated = new ArrayList<>(size - startIdx + 1);
        boolean cruiseModified = false;
        for (int i = startIdx; i < size; i++) {
            double[] wp = active.get(i);
            if (i == landIdx) {
                updated.add(new double[]{wp[0], wp[1], wp[2]});
            } else if (i == approachIdx) {
                updated.add(new double[]{wp[0], wp[1], Math.min(20.0, targetAltAgl)});
            } else {
                updated.add(new double[]{wp[0], wp[1], targetAltAgl});
                cruiseModified = true;
            }
        }
        if (!cruiseModified && peer.hasPosition) {
            updated.addFirst(new double[]{peer.latitude, peer.longitude, targetAltAgl});
        }
        return updated;
    }

    private List<double[]> selectForwardRejoinWaypoints(MavlinkPeerState peer, List<double[]> original) {
        int size = original.size();
        if (size <= 1) {
            return copyWaypoints(original);
        }
        int rejoinIdx;
        if (!peer.hasPosition) {
            rejoinIdx = Math.min(Math.max(1, peer.currentMissionSeq), size - 1);
        } else {
            double metersPerDegLon = 111_320.0 * Math.max(0.1, Math.cos(Math.toRadians(peer.latitude)));
            double bestDistSq = Double.MAX_VALUE;
            int bestSegIdx = 0;
            for (int i = 0; i < size - 1; i++) {
                double[] a = original.get(i);
                double[] b = original.get(i + 1);
                double dSq = pointToSegmentDistanceSqMeters(
                        peer.latitude, peer.longitude, a[0], a[1], b[0], b[1], metersPerDegLon);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    bestSegIdx = i;
                }
            }
            rejoinIdx = Math.min(bestSegIdx + 1, size - 1);
            boolean hasPadApproach = size >= 3 && original.get(size - 1)[2] <= 2.0 && original.get(size - 2)[2] <= 25.0
                    && horizontalDistanceMeters(original.get(size - 2)[0], original.get(size - 2)[1],
                            original.get(size - 1)[0], original.get(size - 1)[1]) <= 5.0;
            if (hasPadApproach && rejoinIdx == size - 1
                    && horizontalDistanceMeters(peer.latitude, peer.longitude,
                            original.get(size - 1)[0], original.get(size - 1)[1]) > 30.0) {
                rejoinIdx = size - 2;
            }
        }
        return copyWaypoints(original.subList(rejoinIdx, size));
    }

    private static List<double[]> copyWaypoints(List<double[]> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return List.of();
        }
        List<double[]> copy = new ArrayList<>(waypoints.size());
        for (double[] wp : waypoints) {
            if (wp != null && wp.length >= 2) {
                copy.add(new double[]{wp[0], wp[1], wp.length >= 3 ? wp[2] : 50.0});
            }
        }
        return List.copyOf(copy);
    }

    private static double horizontalDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earthRadiusM = 6_371_000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return earthRadiusM * c;
    }

    private static double pointToSegmentDistanceSqMeters(
            double pLat, double pLon,
            double aLat, double aLon,
            double bLat, double bLon,
            double metersPerDegLon) {
        double metersPerDegLat = 111_320.0;
        double ax = (aLon - pLon) * metersPerDegLon;
        double ay = (aLat - pLat) * metersPerDegLat;
        double bx = (bLon - pLon) * metersPerDegLon;
        double by = (bLat - pLat) * metersPerDegLat;
        double dx = bx - ax;
        double dy = by - ay;
        double lenSq = dx * dx + dy * dy;
        double t = lenSq > 1e-6 ? Math.max(0.0, Math.min(1.0, -(ax * dx + ay * dy) / lenSq)) : 0.0;
        double projX = ax + t * dx;
        double projY = ay + t * dy;
        return projX * projX + projY * projY;
    }

    private static String extractString(JsonNode node, String... keys) {
        if (node == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            JsonNode val = node.get(key);
            if (val != null && !val.isNull()) {
                String text = val.asText();
                if (text != null && !text.isBlank()) {
                    return text.trim();
                }
            }
        }
        return null;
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
            if (val != null && val.isTextual()) {
                try {
                    return Double.parseDouble(val.asText().trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    private static boolean isSensorFresh(long updatedAtMs, long nowMs) {
        return updatedAtMs > 0L && (nowMs - updatedAtMs) <= SENSOR_STALE_TTL_MS;
    }

    private static void pruneExpiredStatuses(Deque<TimestampedStatus> deque, long nowMs) {
        while (!deque.isEmpty() && (nowMs - deque.peekFirst().recordedAtMs()) > STATUS_TEXT_TTL_MS) {
            deque.pollFirst();
        }
    }

    private static List<String> extractStatusTexts(Deque<TimestampedStatus> deque) {
        if (deque.isEmpty()) {
            return null;
        }
        List<String> copy = new ArrayList<>(deque.size());
        for (TimestampedStatus item : deque) {
            copy.add(item.text());
        }
        return copy;
    }

    private static <T> void pushBounded(Deque<T> deque, T item, int maxSize) {
        if (deque.size() >= maxSize) {
            deque.pollFirst();
        }
        deque.offerLast(item);
    }

    private static String commandKey(int sysId, int mavCmdCode) {
        return sysId + ":" + mavCmdCode;
    }

    private record TimestampedStatus(String text, long recordedAtMs) {
    }

    private static final class ResettableByteArrayInputStream extends InputStream {
        private byte[] buf = new byte[0];
        private int pos;
        private int count;

        void reset(byte[] data, int length) {
            this.buf = data;
            this.pos = 0;
            this.count = Math.max(0, Math.min(length, data.length));
        }

        @Override
        public int read() {
            return pos < count ? (buf[pos++] & 0xFF) : -1;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (pos >= count) {
                return -1;
            }
            int avail = count - pos;
            int toCopy = Math.min(len, avail);
            System.arraycopy(buf, pos, b, off, toCopy);
            pos += toCopy;
            return toCopy;
        }

        @Override
        public int available() {
            return Math.max(0, count - pos);
        }
    }

    private record PeerDbAction(MavlinkPeerState peer, boolean needsResolve, boolean forceLog, boolean needsSocketUpdate) {
    }

    private record PendingMavCommand(String utmCommandId, String utmCommandType) {
    }

    private record BuiltMissionPlan(
            List<MissionItemInt> items,
            int[] seqToWaypointIdx,
            float initialSpeedMs) {
    }

    private record MissionUploadState(
            String utmCommandId,
            List<MissionItemInt> items,
            boolean autoStartMission,
            float initialSpeedMs,
            long startedAtMs) {
    }

    private static final class MavlinkPeerState {
        final int systemId;
        volatile int componentId = DEFAULT_MAV_COMPONENT;
        volatile SocketAddress address;
        volatile String deviceId;
        volatile String deviceIdentifier;
        volatile String droneId;
        final ZonedDateTime connectedAt;
        volatile ZonedDateTime lastSeenAt;
        volatile Instant lastSeenInstant;
        volatile long lastResolutionAttemptMs = 0L;
        volatile boolean warnedUnregistered = false;
        final AtomicBoolean resolutionInFlight = new AtomicBoolean(false);
        final AtomicBoolean socketUpdateInFlight = new AtomicBoolean(false);
        final AtomicReference<GlobalPositionInt> pendingInitialPosition = new AtomicReference<>();

        volatile int autopilotType = MessageNormalizerService.MAV_AUTOPILOT_PX4;
        volatile boolean armed = false;
        volatile String flightMode = "STANDBY";
        volatile String systemStatus = "STANDBY";
        volatile float cruiseSpeedMs = PX4_DEFAULT_CRUISE_SPEED_MS;
        volatile int currentMissionSeq = 0;
        volatile boolean missionModifiedByCommand = false;
        volatile boolean holdingByOperator = false;
        volatile List<double[]> originalMissionWaypoints = List.of();
        volatile List<double[]> activeMissionWaypoints = List.of();
        volatile int[] missionSeqToWaypointIdx = new int[0];
        volatile boolean hasDepartureHome = false;
        volatile double departureHomeLat = 0.0;
        volatile double departureHomeLon = 0.0;

        volatile boolean hasPosition = false;
        volatile double latitude;
        volatile double longitude;
        volatile double altitudeMsl;
        volatile double altitudeAgl;

        volatile Double rollDeg;
        volatile Double pitchDeg;
        volatile Double yawDeg;
        volatile long attitudeUpdatedAtMs;
        volatile Double batteryVoltage;
        volatile long batteryVoltageUpdatedAtMs;
        volatile Double batteryPercentage;
        volatile long batteryPctUpdatedAtMs;
        volatile Double batteryTemperature;
        volatile long batteryTempUpdatedAtMs;
        volatile Double batteryDischargeRate;
        volatile long batteryDischargeUpdatedAtMs;
        volatile Double signalStrength;
        volatile long radioUpdatedAtMs;
        volatile Double gpsHdop;
        volatile Integer gpsSatellites;
        volatile long gpsUpdatedAtMs;
        volatile Double fallbackSpeed;
        volatile Double fallbackHeading;
        volatile Double fallbackVerticalSpeed;
        volatile long vfrHudUpdatedAtMs;

        final Object statusBuffersLock = new Object();
        final Deque<TimestampedStatus> warnings = new ArrayDeque<>(5);
        final Deque<TimestampedStatus> errors = new ArrayDeque<>(5);

        MavlinkPeerState(int systemId, Instant nowInstant, ZonedDateTime nowUtc) {
            this.systemId = systemId;
            this.connectedAt = nowUtc;
            this.lastSeenAt = nowUtc;
            this.lastSeenInstant = nowInstant;
        }

        String endpointString() {
            if (address instanceof InetSocketAddress inet) {
                return "udp://" + inet.getHostString() + ":" + inet.getPort() + " (sysId=" + systemId + ")";
            }
            return "udp://unknown (sysId=" + systemId + ")";
        }
    }
}
