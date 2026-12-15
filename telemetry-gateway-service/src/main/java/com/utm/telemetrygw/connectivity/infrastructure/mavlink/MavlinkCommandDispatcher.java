package com.utm.telemetrygw.connectivity.infrastructure.mavlink;

import static com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkCommandParamsParser.extractCommandWaypoints;
import static com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkCommandParamsParser.extractDouble;
import static com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkCommandParamsParser.extractString;
import static com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkCommandParamsParser.parseParams;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;
import com.utm.telemetrygw.connectivity.domain.model.OutboundDroneCommand;
import com.utm.telemetrygw.connectivity.domain.policy.MavlinkMissionGeometryPolicy;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import io.dronefleet.mavlink.common.CommandAck;
import io.dronefleet.mavlink.common.CommandInt;
import io.dronefleet.mavlink.common.CommandLong;
import io.dronefleet.mavlink.common.MavCmd;
import io.dronefleet.mavlink.common.MavFrame;
import io.dronefleet.mavlink.common.MavResult;
import io.dronefleet.mavlink.util.EnumValue;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

@Slf4j
public class MavlinkCommandDispatcher {

    private static final float PX4_DEFAULT_TAKEOFF_ALT_M = 20.0f;
    private static final float PX4_FORCE_DISARM_MAGIC = 21196.0f;

    private record PendingMavCommand(String utmCommandId, String utmCommandType) {
    }

    private final MavlinkUdpTransport transport;
    private final MavlinkMissionUploader missionUploader;
    private final MavlinkMissionGeometryPolicy geometryPolicy;
    private final MessageNormalizerService normalizerService;
    private final AtomicLong messagesRoutedCount;
    private final Map<String, PendingMavCommand> pendingCommandsByKey = new ConcurrentHashMap<>();
    private volatile Consumer<NormalizedCommandAck> ackHandler;

    public MavlinkCommandDispatcher(
            MavlinkUdpTransport transport,
            MavlinkMissionUploader missionUploader,
            MavlinkMissionGeometryPolicy geometryPolicy,
            MessageNormalizerService normalizerService,
            AtomicLong messagesRoutedCount) {
        this.transport = transport;
        this.missionUploader = missionUploader;
        this.geometryPolicy = geometryPolicy;
        this.normalizerService = normalizerService;
        this.messagesRoutedCount = messagesRoutedCount;
    }

    public void setAckHandler(Consumer<NormalizedCommandAck> ackHandler) {
        this.ackHandler = ackHandler;
    }

    public void removePeerCommands(int sysId) {
        String prefix = sysId + ":";
        pendingCommandsByKey.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public void clearAll() {
        pendingCommandsByKey.clear();
    }

    public boolean dispatch(MavlinkPeerState peer, String deviceId, OutboundDroneCommand command) {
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

    public void pushTelemetryRate(MavlinkPeerState peer, double rateHz, long intervalMs) {
        float intervalUs = intervalMs > 0
                ? intervalMs * 1000.0f
                : (rateHz > 0 ? (float) (1_000_000.0 / rateHz) : 1_000_000.0f);
        try {
            transport.sendMavlink2(peer.address, CommandLong.builder()
                    .targetSystem(peer.systemId).targetComponent(peer.componentId)
                    .command(MavCmd.MAV_CMD_SET_MESSAGE_INTERVAL).confirmation(0)
                    .param1(33.0f).param2(intervalUs).build());
            transport.sendMavlink2(peer.address, CommandLong.builder()
                    .targetSystem(peer.systemId).targetComponent(peer.componentId)
                    .command(MavCmd.MAV_CMD_SET_MESSAGE_INTERVAL).confirmation(0)
                    .param1(30.0f).param2(intervalUs).build());
        } catch (IOException ex) {
            log.debug("Failed to push MAVLink telemetry interval to sysId={}: {}", peer.systemId, ex.getMessage());
        }
    }

    public void handleCommandAck(MavlinkPeerState peer, CommandAck ack) {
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
        Consumer<NormalizedCommandAck> handler = this.ackHandler;
        if (handler != null) {
            handler.accept(new NormalizedCommandAck(
                    pending.utmCommandId, peer.droneId, peer.deviceId, "mavlink",
                    status, "PX4/MAVLink " + pending.utmCommandType + " -> " + resultName, mavResultCode));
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
                transport.sendMavlink2(peer.address, CommandLong.builder()
                        .targetSystem(peer.systemId).targetComponent(peer.componentId)
                        .command(MavCmd.MAV_CMD_COMPONENT_ARM_DISARM).confirmation(0).param1(1.0f).build());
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
            List<double[]> rejoined = geometryPolicy.selectForwardRejoinWaypoints(
                    peer.hasPosition, peer.latitude, peer.longitude, peer.currentMissionSeq, original);
            if (!rejoined.isEmpty()) {
                peer.missionModifiedByCommand = false;
                return missionUploader.startMissionUpload(peer, rejoined, command.commandId(), true, true);
            }
        }
        peer.missionModifiedByCommand = false;
        return sendSetModeCommand(peer, command, false);
    }

    private boolean sendSetModeCommand(MavlinkPeerState peer, OutboundDroneCommand command, boolean loiterMode) {
        if (!loiterMode) {
            missionUploader.sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_CHANGE_SPEED,
                    1.0f, peer.cruiseSpeedMs, -1.0f, 0f, 0f, 0f, 0f);
        }
        if (peer.autopilotType == TelemetryProtocolNormalizer.MAV_AUTOPILOT_ARDUPILOTMEGA) {
            return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_MODE,
                    1.0f, loiterMode ? 5.0f : 3.0f, 0f, 0f, 0f, 0f, 0f);
        }
        return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_MODE,
                1.0f, 4.0f, loiterMode ? 3.0f : 4.0f, 0f, 0f, 0f, 0f);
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
            double safeAlt = Math.max(peer.hasPosition ? peer.altitudeAgl : 0.0,
                    Math.max(reqAltAgl != null && reqAltAgl > 10.0 ? reqAltAgl : 50.0, 40.0));
            List<double[]> explicit = extractCommandWaypoints(params, safeAlt);
            List<double[]> divert = explicit.size() >= 2
                    ? geometryPolicy.normalizeExplicitPadWaypoints(explicit, lat, lon, safeAlt)
                    : geometryPolicy.buildTwoPhasePadWaypoints(peer.hasPosition, peer.latitude, peer.longitude, lat, lon, safeAlt);
            log.info("Executing MAVLink Hub Divert mission to hub '{}' [{}, {}] ({} wps) for sysId={}",
                    targetHubId.trim(), lat, lon, divert.size(), peer.systemId);
            return missionUploader.startMissionUpload(peer, divert, command.commandId(), true, true);
        }
        double groundMsl = peer.hasPosition ? (peer.altitudeMsl - peer.altitudeAgl) : 0.0;
        float targetMsl = reqAltAgl != null ? (float) (groundMsl + reqAltAgl)
                : (peer.hasPosition ? (float) peer.altitudeMsl : 50.0f);
        Double reqSpeed = extractDouble(params, "speed", "targetSpeedMps");
        return sendRepositionCommandInt(peer, command, lat, lon, targetMsl,
                reqSpeed != null && reqSpeed > 0 ? reqSpeed.floatValue() : -1.0f);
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
        double safeRtlAlt = Math.max(20.0, Math.min(400.0,
                Math.max(peer.hasPosition ? peer.altitudeAgl : 0.0,
                        Math.max(reqAltAgl != null && reqAltAgl > 10.0 ? reqAltAgl : 60.0, 40.0))));
        double groundMsl = peer.hasPosition ? (peer.altitudeMsl - peer.altitudeAgl) : 0.0;
        List<double[]> explicit = extractCommandWaypoints(params, safeRtlAlt);
        if (explicit.size() >= 2) {
            double[] lastExplicit = explicit.getLast();
            double resolvedLat = homeLat != null ? homeLat : lastExplicit[0];
            double resolvedLon = homeLon != null ? homeLon : lastExplicit[1];
            missionUploader.sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_SET_HOME,
                    0f, 0f, 0f, 0f, (float) resolvedLat, (float) resolvedLon, (float) groundMsl);
            List<double[]> rtlWaypoints = geometryPolicy.normalizeExplicitPadWaypoints(
                    explicit, resolvedLat, resolvedLon, safeRtlAlt);
            log.info("Executing MAVLink commanded RTH corridor ({} wps) toward [{}, {}] for sysId={}",
                    rtlWaypoints.size(), resolvedLat, resolvedLon, peer.systemId);
            return missionUploader.startMissionUpload(peer, rtlWaypoints, command.commandId(), true, true);
        }
        if (homeLat == null || homeLon == null) {
            return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_NAV_RETURN_TO_LAUNCH, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
        }
        missionUploader.sendFireAndForgetCommandLong(peer, MavCmd.MAV_CMD_DO_SET_HOME,
                0f, 0f, 0f, 0f, homeLat.floatValue(), homeLon.floatValue(), (float) groundMsl);
        List<double[]> rtlWaypoints = geometryPolicy.buildBacktrackWaypoints(
                peer.hasPosition, peer.latitude, peer.longitude,
                peer.originalMissionWaypoints, homeLat, homeLon, safeRtlAlt);
        log.info("Executing MAVLink Departure-Hub RTH mission ({} wps) toward [{}, {}] at {}m AGL -> LAND for sysId={}",
                rtlWaypoints.size(), homeLat, homeLon, Math.round(safeRtlAlt), peer.systemId);
        return missionUploader.startMissionUpload(peer, rtlWaypoints, command.commandId(), true, true);
    }

    private boolean handleSetAltitudeCommand(
            MavlinkPeerState peer, OutboundDroneCommand command, String cmdType, JsonNode params) {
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
            List<double[]> updatedRemaining = geometryPolicy.buildRemainingAltitudeAdjustedWaypoints(
                    peer.hasPosition, peer.latitude, peer.longitude, peer.currentMissionSeq, active, clampedAlt);
            if (!updatedRemaining.isEmpty()) {
                peer.missionModifiedByCommand = true;
                log.info("Updating MAVLink remaining mission ({} wps) altitude to {}m AGL for sysId={}",
                        updatedRemaining.size(), Math.round(clampedAlt), peer.systemId);
                return missionUploader.startMissionUpload(peer, updatedRemaining, command.commandId(), true, true);
            }
        }

        if (!peer.hasPosition) {
            log.warn("Cannot send SET_ALTITUDE to sysId={}: position not yet known", peer.systemId);
            return false;
        }
        double groundMsl = peer.altitudeMsl - peer.altitudeAgl;
        return sendRepositionCommandInt(peer, command, peer.latitude, peer.longitude, (float) (groundMsl + clampedAlt), -1.0f);
    }

    private boolean sendRepositionCommandInt(
            MavlinkPeerState peer, OutboundDroneCommand command,
            double lat, double lon, float targetAltMsl, float speed) {
        int mavCmdCode = EnumValue.of(MavCmd.MAV_CMD_DO_REPOSITION).value();
        pendingCommandsByKey.put(commandKey(peer.systemId, mavCmdCode),
                new PendingMavCommand(command.commandId(), command.commandType()));
        try {
            CommandInt cmdInt = CommandInt.builder()
                    .targetSystem(peer.systemId).targetComponent(peer.componentId)
                    .frame(MavFrame.MAV_FRAME_GLOBAL_INT).command(MavCmd.MAV_CMD_DO_REPOSITION)
                    .current(0).autocontinue(1)
                    .param1(speed).param2(1.0f).param3(0.0f).param4(Float.NaN)
                    .x((int) Math.round(lat * 1e7)).y((int) Math.round(lon * 1e7)).z(targetAltMsl)
                    .build();
            transport.sendMavlink2(peer.address, cmdInt);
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
            return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_HOME, 1f, 0f, 0f, 0f, 0f, 0f, 0f);
        }
        return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_SET_HOME,
                0f, 0f, 0f, 0f, lat.floatValue(), lon.floatValue(), alt != null ? alt.floatValue() : 0f);
    }

    private boolean sendConfigureSpeed(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        Double speed = extractDouble(params, "targetSpeedMps", "cruiseSpeedMs", "cruiseSpeed", "speed", "targetSpeed");
        float targetSpeed = speed != null && speed > 0
                ? (float) Math.max(2.0, Math.min(30.0, speed))
                : MavlinkPeerState.PX4_DEFAULT_CRUISE_SPEED_MS;
        peer.cruiseSpeedMs = targetSpeed;
        return sendSimpleCommandLong(peer, command, MavCmd.MAV_CMD_DO_CHANGE_SPEED,
                1.0f, targetSpeed, -1.0f, 0f, 0f, 0f, 0f);
    }

    private boolean handleUpdateMissionCommand(MavlinkPeerState peer, OutboundDroneCommand command, JsonNode params) {
        List<double[]> waypoints = extractCommandWaypoints(params, 50.0);
        if (waypoints.isEmpty()) {
            return false;
        }
        List<double[]> snapshot = geometryPolicy.copyWaypoints(waypoints);
        peer.originalMissionWaypoints = snapshot;
        peer.missionModifiedByCommand = false;
        peer.holdingByOperator = false;
        boolean airborneReupload = peer.armed && peer.altitudeAgl >= 2.0;
        return missionUploader.startMissionUpload(peer, snapshot, command.commandId(), true, airborneReupload);
    }

    private boolean sendSimpleCommandLong(
            MavlinkPeerState peer, OutboundDroneCommand command, MavCmd mavCmd,
            float p1, float p2, float p3, float p4, float p5, float p6, float p7) {
        int mavCmdCode = EnumValue.of(mavCmd).value();
        pendingCommandsByKey.put(commandKey(peer.systemId, mavCmdCode),
                new PendingMavCommand(command.commandId(), command.commandType()));
        try {
            transport.sendMavlink2(peer.address, CommandLong.builder()
                    .targetSystem(peer.systemId).targetComponent(peer.componentId)
                    .command(mavCmd).confirmation(0)
                    .param1(p1).param2(p2).param3(p3).param4(p4)
                    .param5(p5).param6(p6).param7(p7).build());
            messagesRoutedCount.incrementAndGet();
            return true;
        } catch (IOException ex) {
            pendingCommandsByKey.remove(commandKey(peer.systemId, mavCmdCode));
            log.warn("Failed to send MAVLink CommandLong {} to sysId={}: {}", mavCmd, peer.systemId, ex.getMessage());
            return false;
        }
    }

    private static String commandKey(int sysId, int mavCmdCode) {
        return sysId + ":" + mavCmdCode;
    }
}
