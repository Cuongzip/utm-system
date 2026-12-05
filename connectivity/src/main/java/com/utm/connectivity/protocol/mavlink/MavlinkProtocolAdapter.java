package com.utm.connectivity.protocol.mavlink;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.commonlibrary.config.CommonJacksonConfig;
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
import io.dronefleet.mavlink.common.MissionItemInt;
import io.dronefleet.mavlink.common.MissionRequestInt;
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
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

@Component
@Slf4j
public class MavlinkProtocolAdapter implements ProtocolAdapter {

    private static final int UDP_BUFFER_SIZE = 4096;
    private static final int DEFAULT_MAV_COMPONENT = 1;
    private static final float PX4_DEFAULT_TAKEOFF_ALT_M = 20.0f;
    private static final float PX4_FORCE_DISARM_MAGIC = 21196.0f;
    private static final long RESOLUTION_RETRY_INTERVAL_MS = 5_000L;

    private final MavlinkProperties properties;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final MessageNormalizerService normalizerService;

    private final ByteArrayOutputStream outboundBuffer = new ByteArrayOutputStream(512);
    private final MavlinkConnection outboundConnection =
            MavlinkConnection.create(InputStream.nullInputStream(), outboundBuffer);
    private final Object outboundLock = new Object();

    private final Map<Integer, MavlinkPeerState> peersBySysId = new ConcurrentHashMap<>();
    private final Map<String, Integer> deviceIdToSysId = new ConcurrentHashMap<>();
    private final Map<String, PendingMavCommand> pendingCommandsByKey = new ConcurrentHashMap<>();
    private final Map<Integer, MissionUploadState> missionUploadsBySysId = new ConcurrentHashMap<>();
    private final AtomicLong messagesRoutedCount = new AtomicLong();
    private final AtomicBoolean running = new AtomicBoolean(false);

    private volatile DatagramSocket socket;
    private volatile Thread receiverThread;
    private volatile Consumer<NormalizedTelemetryMessage> telemetryHandler;
    private volatile Consumer<NormalizedCommandAck> ackHandler;

    public MavlinkProtocolAdapter(
            MavlinkProperties properties,
            DeviceRegistrationRepository deviceRegistrationRepository,
            MessageNormalizerService normalizerService) {
        this.properties = properties != null ? properties : new MavlinkProperties();
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.normalizerService = normalizerService;
    }

    @PostConstruct
    public void start() {
        if (!properties.isEnabled()) {
            log.info("MAVLink UDP adapter disabled (utm.mavlink.enabled=false)");
            return;
        }
        startOnPort(properties.getUdpPort());
    }

    public synchronized void startOnPort(int port) {
        if (running.get()) {
            return;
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
    }

    @PreDestroy
    public synchronized void shutdown() {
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
        peersBySysId.clear();
        deviceIdToSysId.clear();
        pendingCommandsByKey.clear();
        missionUploadsBySysId.clear();
    }

    public int getBoundPort() {
        DatagramSocket activeSocket = this.socket;
        return activeSocket != null ? activeSocket.getLocalPort() : -1;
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
            case "TAKEOFF" -> sendTakeoff(peer, command, params);
            case "LAND" -> sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_NAV_LAND,
                    0f, 0f, 0f, Float.NaN, Float.NaN, Float.NaN, Float.NaN);
            case "RTL", "RTH" -> sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_NAV_RETURN_TO_LAUNCH,
                    0f, 0f, 0f, 0f, 0f, 0f, 0f);
            case "HOVER", "PAUSE" -> sendSetModeCommand(peer, command, true);
            case "RESUME" -> sendSetModeCommand(peer, command, false);
            case "GOTO" -> sendGotoReposition(peer, command, params);
            case "SET_ALTITUDE", "CLIMB", "DESCEND" -> sendSetAltitudeReposition(peer, command, params);
            case "EMERGENCY_STOP" -> sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_COMPONENT_ARM_DISARM,
                    0f, PX4_FORCE_DISARM_MAGIC, 0f, 0f, 0f, 0f, 0f);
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
        float intervalUs = intervalMs > 0 ? intervalMs * 1000.0f : (rateHz > 0 ? (float) (1_000_000.0 / rateHz) : 1_000_000.0f);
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
        return startMissionUpload(findPeerByDeviceId(deviceId), waypointsLatLonAlt, null);
    }

    @Scheduled(fixedRate = 1000)
    public void sendGcsHeartbeats() {
        if (!isEnabled() || peersBySysId.isEmpty()) {
            return;
        }
        Heartbeat gcsHeartbeat = Heartbeat.builder()
                .type(MavType.MAV_TYPE_GCS)
                .autopilot(MavAutopilot.MAV_AUTOPILOT_INVALID)
                .baseMode(EnumValue.create(0))
                .customMode(0L)
                .systemStatus(MavState.MAV_STATE_ACTIVE)
                .mavlinkVersion(3)
                .build();
        for (MavlinkPeerState peer : peersBySysId.values()) {
            if (peer.address != null) {
                try {
                    sendMavlink2(peer.address, gcsHeartbeat);
                } catch (IOException ex) {
                    log.debug("Failed to send GCS heartbeat to {}: {}", peer.endpointString(), ex.getMessage());
                }
            }
        }
    }

    @Scheduled(fixedDelay = 5000)
    public void sweepStalePeers() {
        Instant cutoff = Instant.now().minusSeconds(Math.max(5, properties.getPeerTimeoutSeconds()));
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
        while (running.get() && !activeSocket.isClosed()) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                activeSocket.receive(packet);
                handleDatagram(packet.getData(), packet.getLength(), packet.getSocketAddress());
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

    private void handleDatagram(byte[] data, int length, SocketAddress senderAddress) {
        if (length <= 0) {
            return;
        }
        MavlinkConnection rxConn = MavlinkConnection.create(
                new ByteArrayInputStream(data, 0, length),
                OutputStream.nullOutputStream());
        while (true) {
            try {
                MavlinkMessage<?> msg = rxConn.next();
                if (msg == null) {
                    break;
                }
                processMavlinkMessage(msg, senderAddress);
            } catch (EOFException eof) {
                break;
            } catch (IOException ex) {
                log.debug("Malformed MAVLink packet from {}: {}", senderAddress, ex.getMessage());
                break;
            }
        }
    }

    private void processMavlinkMessage(MavlinkMessage<?> msg, SocketAddress senderAddress) {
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

        MavlinkPeerState peer = peersBySysId.computeIfAbsent(sysId, id -> new MavlinkPeerState(id));
        boolean endpointChanged = !Objects.equals(peer.address, senderAddress);
        peer.address = senderAddress;
        if (compId > 0) {
            peer.componentId = compId;
        }
        peer.lastSeenInstant = Instant.now();
        peer.lastSeenAt = ZonedDateTime.now(ZoneOffset.UTC);

        if (peer.deviceId == null) {
            tryResolveDeviceRegistration(peer, endpointChanged);
        } else if (endpointChanged) {
            updateDeviceOnlineSocket(peer);
        }

        if (payload instanceof Heartbeat hb) {
            handleHeartbeat(peer, hb);
        } else if (payload instanceof GlobalPositionInt pos) {
            handleGlobalPositionInt(peer, pos);
        } else if (payload instanceof Attitude att) {
            peer.rollDeg = Math.toDegrees(att.roll());
            peer.pitchDeg = Math.toDegrees(att.pitch());
            double yawDeg = Math.toDegrees(att.yaw());
            peer.yawDeg = yawDeg < 0 ? yawDeg + 360.0 : yawDeg;
        } else if (payload instanceof SysStatus sys) {
            if (sys.voltageBattery() > 0 && sys.voltageBattery() != 65535) {
                peer.batteryVoltage = sys.voltageBattery() / 1000.0;
            }
            if (sys.batteryRemaining() >= 0 && sys.batteryRemaining() <= 100) {
                peer.batteryPercentage = (double) sys.batteryRemaining();
            }
            if (sys.currentBattery() >= 0) {
                peer.batteryDischargeRate = sys.currentBattery() / 100.0;
            }
        } else if (payload instanceof BatteryStatus bat) {
            if (bat.batteryRemaining() >= 0 && bat.batteryRemaining() <= 100) {
                peer.batteryPercentage = (double) bat.batteryRemaining();
            }
            if (bat.temperature() != Short.MAX_VALUE) {
                peer.batteryTemperature = bat.temperature() / 100.0;
            }
        } else if (payload instanceof GpsRawInt gps) {
            if (gps.satellitesVisible() != 255) {
                peer.gpsSatellites = gps.satellitesVisible();
            }
            if (gps.eph() != 65535) {
                peer.gpsHdop = gps.eph() / 100.0;
            }
        } else if (payload instanceof VfrHud hud) {
            peer.fallbackSpeed = (double) hud.groundspeed();
            peer.fallbackHeading = (double) hud.heading();
            peer.fallbackVerticalSpeed = (double) hud.climb();
        } else if (payload instanceof Statustext st) {
            recordStatusText(peer, st);
        } else if (payload instanceof CommandAck ack) {
            handleCommandAck(peer, ack);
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

    private void handleGlobalPositionInt(MavlinkPeerState peer, GlobalPositionInt pos) {
        double lat = pos.lat() / 1e7;
        double lon = pos.lon() / 1e7;
        double altMsl = pos.alt() / 1000.0;
        double altAgl = pos.relativeAlt() / 1000.0;
        double vx = pos.vx() / 100.0;
        double vy = pos.vy() / 100.0;
        double vz = pos.vz() / 100.0;
        double speed = Math.hypot(vx, vy);
        double verticalSpeed = (pos.vz() != 0 || peer.fallbackVerticalSpeed == null) ? -vz : peer.fallbackVerticalSpeed;
        Double heading = pos.hdg() != 65535 ? pos.hdg() / 100.0 : peer.fallbackHeading;

        peer.latitude = lat;
        peer.longitude = lon;
        peer.altitudeMsl = altMsl;
        peer.altitudeAgl = altAgl;
        peer.hasPosition = true;

        if (peer.deviceId == null || peer.droneId == null) {
            return;
        }

        List<String> warningsCopy;
        List<String> errorsCopy;
        synchronized (peer.statusBuffersLock) {
            warningsCopy = peer.warnings.isEmpty() ? null : new ArrayList<>(peer.warnings);
            errorsCopy = peer.errors.isEmpty() ? null : new ArrayList<>(peer.errors);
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
                speed > 0 || peer.fallbackSpeed == null ? speed : peer.fallbackSpeed,
                verticalSpeed,
                heading,
                peer.pitchDeg,
                peer.rollDeg,
                peer.yawDeg != null ? peer.yawDeg : heading,
                peer.batteryPercentage,
                peer.batteryVoltage,
                peer.batteryTemperature,
                peer.batteryDischargeRate,
                100.0,
                peer.gpsHdop,
                peer.gpsSatellites,
                peer.flightMode,
                peer.systemStatus,
                peer.armed,
                warningsCopy,
                errorsCopy,
                ZonedDateTime.now(ZoneOffset.UTC)
        );

        messagesRoutedCount.incrementAndGet();
        Consumer<NormalizedTelemetryMessage> handler = this.telemetryHandler;
        if (handler != null) {
            handler.accept(normalized);
        }
    }

    private void recordStatusText(MavlinkPeerState peer, Statustext st) {
        String text = st.text() != null ? st.text().replace("\0", "").trim() : "";
        if (text.isBlank()) {
            return;
        }
        int sev = st.severity() != null ? st.severity().value() : 6;
        synchronized (peer.statusBuffersLock) {
            if (sev <= 3) {
                pushBounded(peer.errors, text, 5);
            } else if (sev == 4) {
                pushBounded(peer.warnings, text, 5);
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

    private boolean sendSetModeCommand(MavlinkPeerState peer, OutboundDroneCommand command, boolean loiterMode) {
        if (peer.autopilotType == MessageNormalizerService.MAV_AUTOPILOT_ARDUPILOTMEGA) {
            float arduMode = loiterMode ? 5.0f : 3.0f;
            return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_MODE,
                    1.0f, arduMode, 0f, 0f, 0f, 0f, 0f);
        }
        float subMode = loiterMode ? 3.0f : 4.0f;
        return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_MODE,
                1.0f, 4.0f, subMode, 0f, 0f, 0f, 0f);
    }

    private boolean sendGotoReposition(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        Double lat = extractDouble(params, "latitude", "lat");
        Double lon = extractDouble(params, "longitude", "lon", "lng");
        if (lat == null || lon == null) {
            log.warn("MAVLink GOTO command {} missing latitude/longitude", command.commandId());
            return false;
        }
        Double reqAltAgl = extractDouble(params, "altitude", "alt", "targetAltitude", "targetAltitudeM");
        double groundMsl = peer.hasPosition ? (peer.altitudeMsl - peer.altitudeAgl) : 0.0;
        float targetMsl = reqAltAgl != null
                ? (float) (groundMsl + reqAltAgl)
                : (peer.hasPosition ? (float) peer.altitudeMsl : 50.0f);
        Double reqSpeed = extractDouble(params, "speed");
        float speed = reqSpeed != null && reqSpeed > 0 ? reqSpeed.floatValue() : -1.0f;

        return sendRepositionCommandInt(peer, command, lat, lon, targetMsl, speed);
    }

    private boolean sendSetAltitudeReposition(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        if (!peer.hasPosition) {
            log.warn("Cannot send SET_ALTITUDE to sysId={}: position not yet known", peer.systemId);
            return false;
        }
        Double reqAltAgl = extractDouble(params, "targetAltitude", "targetAltitudeM", "altitude", "alt");
        if (reqAltAgl == null) {
            return false;
        }
        double groundMsl = peer.altitudeMsl - peer.altitudeAgl;
        float targetMsl = (float) (groundMsl + reqAltAgl);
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
        Double speed = extractDouble(params, "cruiseSpeed", "speed", "targetSpeed");
        float targetSpeed = speed != null && speed > 0 ? speed.floatValue() : 15.0f;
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
        return startMissionUpload(peer, waypoints, command.commandId());
    }

    private boolean startMissionUpload(
            MavlinkPeerState peer,
            List<double[]> waypointsLatLonAlt,
            String utmCommandId) {
        if (peer == null || peer.address == null || waypointsLatLonAlt == null || waypointsLatLonAlt.isEmpty()) {
            return false;
        }
        List<MissionItemInt> items = new ArrayList<>(waypointsLatLonAlt.size());
        for (int i = 0; i < waypointsLatLonAlt.size(); i++) {
            double[] wp = waypointsLatLonAlt.get(i);
            double lat = wp[0];
            double lon = wp[1];
            float altRel = wp.length >= 3 ? (float) wp[2] : 50.0f;
            MavCmd cmd = MavCmd.MAV_CMD_NAV_WAYPOINT;
            if (i == 0 && (!peer.armed || peer.altitudeAgl < 2.0)) {
                cmd = MavCmd.MAV_CMD_NAV_TAKEOFF;
            } else if (i == waypointsLatLonAlt.size() - 1 && altRel <= 2.0f) {
                cmd = MavCmd.MAV_CMD_NAV_LAND;
            }
            items.add(MissionItemInt.builder()
                    .targetSystem(peer.systemId)
                    .targetComponent(peer.componentId)
                    .seq(i)
                    .frame(MavFrame.MAV_FRAME_GLOBAL_RELATIVE_ALT_INT)
                    .command(cmd)
                    .current(i == 0 ? 1 : 0)
                    .autocontinue(1)
                    .param1(0f)
                    .param2(2.0f)
                    .param3(0f)
                    .param4(Float.NaN)
                    .x((int) Math.round(lat * 1e7))
                    .y((int) Math.round(lon * 1e7))
                    .z(altRel)
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION)
                    .build());
        }

        missionUploadsBySysId.put(peer.systemId, new MissionUploadState(utmCommandId, items));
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
        byte[] frame;
        synchronized (outboundLock) {
            outboundBuffer.reset();
            outboundConnection.send2(properties.getGcsSystemId(), properties.getGcsComponentId(), payload);
            frame = outboundBuffer.toByteArray();
        }
        activeSocket.send(new DatagramPacket(frame, frame.length, target));
    }

    private void tryResolveDeviceRegistration(MavlinkPeerState peer, boolean forceLog) {
        long nowMs = System.currentTimeMillis();
        if (nowMs - peer.lastResolutionAttemptMs < RESOLUTION_RETRY_INTERVAL_MS) {
            return;
        }
        peer.lastResolutionAttemptMs = nowMs;

        Optional<DeviceRegistration> match = findMatchingDevice(peer.systemId);
        if (match.isPresent()) {
            DeviceRegistration reg = match.get();
            peer.deviceId = reg.getId();
            peer.deviceIdentifier = reg.getDeviceIdentifier();
            peer.droneId = reg.getDroneId();
            deviceIdToSysId.put(reg.getId(), peer.systemId);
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
            deviceRegistrationRepository.findById(peer.deviceId).ifPresent(reg -> {
                if (reg.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED) {
                    return;
                }
                reg.setConnectionStatus(DeviceConnectionStatus.ONLINE);
                reg.setSocketId(peer.endpointString());
                reg.setLastSeenAt(ZonedDateTime.now(ZoneOffset.UTC));
                deviceRegistrationRepository.save(reg);
            });
        } catch (Exception ex) {
            log.debug("Failed to update socketId for device {}: {}", peer.deviceId, ex.getMessage());
        }
    }

    private void markDeviceOffline(String deviceId) {
        try {
            deviceRegistrationRepository.findById(deviceId).ifPresent(reg -> {
                reg.setConnectionStatus(DeviceConnectionStatus.OFFLINE);
                reg.setSocketId(null);
                deviceRegistrationRepository.save(reg);
            });
        } catch (Exception ex) {
            log.debug("Failed to mark MAVLink device {} offline: {}", deviceId, ex.getMessage());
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

    private static void pushBounded(Deque<String> deque, String item, int maxSize) {
        if (deque.size() >= maxSize) {
            deque.pollFirst();
        }
        deque.offerLast(item);
    }

    private static String commandKey(int sysId, int mavCmdCode) {
        return sysId + ":" + mavCmdCode;
    }

    private record PendingMavCommand(String utmCommandId, String utmCommandType) {
    }

    private record MissionUploadState(String utmCommandId, List<MissionItemInt> items) {
    }

    private static final class MavlinkPeerState {
        final int systemId;
        volatile int componentId = DEFAULT_MAV_COMPONENT;
        volatile SocketAddress address;
        volatile String deviceId;
        volatile String deviceIdentifier;
        volatile String droneId;
        final ZonedDateTime connectedAt = ZonedDateTime.now(ZoneOffset.UTC);
        volatile ZonedDateTime lastSeenAt = ZonedDateTime.now(ZoneOffset.UTC);
        volatile Instant lastSeenInstant = Instant.now();
        volatile long lastResolutionAttemptMs = 0L;
        volatile boolean warnedUnregistered = false;

        volatile int autopilotType = MessageNormalizerService.MAV_AUTOPILOT_PX4;
        volatile boolean armed = false;
        volatile String flightMode = "STANDBY";
        volatile String systemStatus = "STANDBY";

        volatile boolean hasPosition = false;
        volatile double latitude;
        volatile double longitude;
        volatile double altitudeMsl;
        volatile double altitudeAgl;

        volatile Double rollDeg;
        volatile Double pitchDeg;
        volatile Double yawDeg;
        volatile Double batteryVoltage;
        volatile Double batteryPercentage;
        volatile Double batteryTemperature;
        volatile Double batteryDischargeRate;
        volatile Double gpsHdop;
        volatile Integer gpsSatellites;
        volatile Double fallbackSpeed;
        volatile Double fallbackHeading;
        volatile Double fallbackVerticalSpeed;

        final Object statusBuffersLock = new Object();
        final Deque<String> warnings = new ArrayDeque<>(5);
        final Deque<String> errors = new ArrayDeque<>(5);

        MavlinkPeerState(int systemId) {
            this.systemId = systemId;
        }

        String endpointString() {
            if (address instanceof InetSocketAddress inet) {
                return "udp://" + inet.getHostString() + ":" + inet.getPort() + " (sysId=" + systemId + ")";
            }
            return "udp://unknown (sysId=" + systemId + ")";
        }
    }
}
