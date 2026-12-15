package com.utm.telemetrygw.connectivity.infrastructure.mavlink;

import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;
import com.utm.telemetrygw.connectivity.domain.policy.MavlinkMissionGeometryPolicy;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import io.dronefleet.mavlink.common.CommandLong;
import io.dronefleet.mavlink.common.MavCmd;
import io.dronefleet.mavlink.common.MavFrame;
import io.dronefleet.mavlink.common.MavMissionResult;
import io.dronefleet.mavlink.common.MavMissionType;
import io.dronefleet.mavlink.common.MissionAck;
import io.dronefleet.mavlink.common.MissionCount;
import io.dronefleet.mavlink.common.MissionItemInt;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

@Slf4j
public class MavlinkMissionUploader {

    private static final float PX4_DEFAULT_TAKEOFF_ALT_M = 20.0f;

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

    private final MavlinkUdpTransport transport;
    private final MavlinkMissionGeometryPolicy geometryPolicy;
    private final AtomicLong messagesRoutedCount;
    private final Map<Integer, MissionUploadState> missionUploadsBySysId = new ConcurrentHashMap<>();
    private volatile Consumer<NormalizedCommandAck> ackHandler;

    public MavlinkMissionUploader(
            MavlinkUdpTransport transport,
            MavlinkMissionGeometryPolicy geometryPolicy,
            AtomicLong messagesRoutedCount) {
        this.transport = transport;
        this.geometryPolicy = geometryPolicy;
        this.messagesRoutedCount = messagesRoutedCount;
    }

    public void setAckHandler(Consumer<NormalizedCommandAck> ackHandler) {
        this.ackHandler = ackHandler;
    }

    public void removePeerUploads(int sysId) {
        missionUploadsBySysId.remove(sysId);
    }

    public void clearAll() {
        missionUploadsBySysId.clear();
    }

    public boolean startMissionUpload(
            MavlinkPeerState peer,
            List<double[]> waypointsLatLonAlt,
            String utmCommandId,
            boolean autoStartMission,
            boolean airborneReupload) {
        if (peer == null || peer.address == null || waypointsLatLonAlt == null || waypointsLatLonAlt.isEmpty()) {
            return false;
        }
        List<double[]> activeSnapshot = geometryPolicy.copyWaypoints(waypointsLatLonAlt);
        boolean groundTakeoff = !airborneReupload && (!peer.armed || peer.altitudeAgl < 2.0);
        double cruiseSpeed = Math.max(MavlinkMissionGeometryPolicy.MIN_APPROACH_SPEED_MS,
                peer.cruiseSpeedMs > 0f ? peer.cruiseSpeedMs : MavlinkPeerState.PX4_DEFAULT_CRUISE_SPEED_MS);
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
            transport.sendMavlink2(peer.address, MissionCount.builder()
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

    public void handleMissionRequest(MavlinkPeerState peer, int seq) {
        MissionUploadState upload = missionUploadsBySysId.get(peer.systemId);
        if (upload == null || seq < 0 || seq >= upload.items.size()) {
            return;
        }
        try {
            transport.sendMavlink2(peer.address, upload.items.get(seq));
        } catch (IOException ex) {
            log.warn("Failed to send MissionItemInt seq={} to sysId={}: {}", seq, peer.systemId, ex.getMessage());
        }
    }

    @SuppressWarnings("deprecation")
    public Integer extractLegacyMissionRequestSeq(Object payload) {
        if (payload instanceof io.dronefleet.mavlink.common.MissionRequest req) {
            return req.seq();
        }
        return null;
    }

    public void handleMissionAck(MavlinkPeerState peer, MissionAck ack) {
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
            if (peer.autopilotType == TelemetryProtocolNormalizer.MAV_AUTOPILOT_ARDUPILOTMEGA) {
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
                        "mavlink",
                        accepted ? "COMPLETED" : "FAILED",
                        "Mission upload " + resultName,
                        resultCode));
            }
        }
    }

    public int resolveLogicalWaypointIndex(MavlinkPeerState peer, int missionSeq) {
        int clampedSeq = Math.max(0, missionSeq);
        int[] map = peer.missionSeqToWaypointIdx;
        if (map != null && map.length > 0) {
            return map[Math.min(clampedSeq, map.length - 1)];
        }
        return clampedSeq;
    }

    public void sendFireAndForgetCommandLong(
            MavlinkPeerState peer,
            MavCmd mavCmd,
            float p1, float p2, float p3, float p4, float p5, float p6, float p7) {
        if (peer == null || peer.address == null) {
            return;
        }
        try {
            transport.sendMavlink2(peer.address, CommandLong.builder()
                    .targetSystem(peer.systemId)
                    .targetComponent(peer.componentId)
                    .command(mavCmd)
                    .confirmation(0)
                    .param1(p1).param2(p2).param3(p3).param4(p4)
                    .param5(p5).param6(p6).param7(p7)
                    .build());
            messagesRoutedCount.incrementAndGet();
        } catch (IOException ex) {
            log.debug("Failed to send MAVLink CommandLong {} to sysId={}: {}", mavCmd, peer.systemId, ex.getMessage());
        }
    }

    /**
     * Inserts on-corridor pre-Top-of-Descent (TOD) deceleration points with {@code MAV_CMD_DO_CHANGE_SPEED}
     * whenever a sloped descent leg's Z-rate-limited horizontal speed is significantly below cruise speed.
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
                if (peer.hasPosition && geometryPolicy.horizontalDistanceMeters(peer.latitude, peer.longitude, lat, lon) <= 150.0) {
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
            legTargetSpeed[k] = geometryPolicy.computeDescentSafeLegSpeed(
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
                double decelLeadM = geometryPolicy.computeDecelLeadMeters(currentSpeed, nextLegSpeed);
                if (peer.hasPosition) {
                    double distToW0 = geometryPolicy.horizontalDistanceMeters(
                            peer.latitude, peer.longitude, resolvedLats[0], resolvedLons[0]);
                    if (distToW0 >= decelLeadM + MavlinkMissionGeometryPolicy.MIN_DECEL_SPLIT_REMAINDER_M) {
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
                    double decelLeadM = geometryPolicy.computeDecelLeadMeters(currentSpeed, nextLegSpeed);
                    double prevLegHorizM = geometryPolicy.horizontalDistanceMeters(
                            resolvedLats[i - 1], resolvedLons[i - 1], resolvedLats[i], resolvedLons[i]);
                    if (prevLegHorizM >= decelLeadM + MavlinkMissionGeometryPolicy.MIN_DECEL_SPLIT_REMAINDER_M) {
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
                    double nextLegHorizM = geometryPolicy.horizontalDistanceMeters(
                            resolvedLats[i], resolvedLons[i], resolvedLats[i + 1], resolvedLons[i + 1]);
                    if (nextLegHorizM >= MavlinkMissionGeometryPolicy.MIN_SLOPED_DESCENT_HORIZ_M) {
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
}
