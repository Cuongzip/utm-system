package com.utm.connectivity.protocol.mavlink;

import com.utm.connectivity.model.DeviceRegistration;
import com.utm.connectivity.model.enumeration.DeviceConnectionStatus;
import com.utm.connectivity.model.enumeration.DeviceRegistrationStatus;
import com.utm.connectivity.model.enumeration.DeviceType;
import com.utm.connectivity.protocol.MessageNormalizerService;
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
import io.dronefleet.mavlink.common.GpsFixType;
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
import io.dronefleet.mavlink.common.SysStatus;
import io.dronefleet.mavlink.minimal.Heartbeat;
import io.dronefleet.mavlink.minimal.MavAutopilot;
import io.dronefleet.mavlink.minimal.MavModeFlag;
import io.dronefleet.mavlink.minimal.MavState;
import io.dronefleet.mavlink.minimal.MavType;
import io.dronefleet.mavlink.util.EnumValue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: MavlinkProtocolAdapter (UDP Loopback with Mock PX4 SITL)")
class MavlinkProtocolAdapterTest {

    @Mock
    private DeviceRegistrationRepository deviceRegistrationRepository;

    private MavlinkProtocolAdapter adapter;
    private DatagramSocket mockPx4Socket;
    private InetSocketAddress adapterAddress;
    private ByteArrayOutputStream px4OutBuffer;
    private MavlinkConnection px4OutConn;

    private final List<NormalizedTelemetryMessage> receivedTelemetry = new CopyOnWriteArrayList<>();
    private final List<NormalizedCommandAck> receivedAcks = new CopyOnWriteArrayList<>();
    private DeviceRegistration px4Device;

    @BeforeEach
    void setUp() throws Exception {
        MavlinkProperties properties = new MavlinkProperties();
        properties.setEnabled(true);
        properties.setUdpPort(0);
        properties.setGcsSystemId(255);
        properties.setGcsComponentId(190);
        properties.setPeerTimeoutSeconds(15);

        px4Device = DeviceRegistration.builder()
                .id("dev-px4-1")
                .deviceType(DeviceType.DRONE)
                .droneId("drn-px4-1")
                .deviceIdentifier("PX4-1")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .connectionStatus(DeviceConnectionStatus.OFFLINE)
                .supportedProtocols(List.of("mavlink"))
                .build();

        lenient().when(deviceRegistrationRepository.findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED))
                .thenReturn(List.of(px4Device));
        lenient().when(deviceRegistrationRepository.findById("dev-px4-1"))
                .thenReturn(Optional.of(px4Device));
        lenient().when(deviceRegistrationRepository.save(any(DeviceRegistration.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        adapter = new MavlinkProtocolAdapter(properties, deviceRegistrationRepository, new MessageNormalizerService());
        adapter.setTelemetryHandler(receivedTelemetry::add);
        adapter.setAckHandler(receivedAcks::add);
        adapter.startOnPort(0);

        adapterAddress = new InetSocketAddress("127.0.0.1", adapter.getBoundPort());
        mockPx4Socket = new DatagramSocket(0);
        mockPx4Socket.setSoTimeout(2000);

        px4OutBuffer = new ByteArrayOutputStream();
        px4OutConn = MavlinkConnection.create(InputStream.nullInputStream(), px4OutBuffer);
    }

    @AfterEach
    void tearDown() {
        if (adapter != null) {
            adapter.shutdown();
        }
        if (mockPx4Socket != null && !mockPx4Socket.isClosed()) {
            mockPx4Socket.close();
        }
    }

    @Test
    @DisplayName("Should fuse PX4 MAVLink v2 telemetry packets and broadcast 1Hz GCS heartbeat")
    void udpTelemetryFusion_andGcsHeartbeat_workEndToEnd() throws Exception {
        long px4AutoLoiter = ((long) 4 << 16) | ((long) 3 << 24);
        sendFromMockPx4(
                Heartbeat.builder()
                        .type(MavType.MAV_TYPE_QUADROTOR)
                        .autopilot(MavAutopilot.MAV_AUTOPILOT_PX4)
                        .baseMode(EnumValue.create(128))
                        .customMode(px4AutoLoiter)
                        .systemStatus(MavState.MAV_STATE_ACTIVE)
                        .mavlinkVersion(3)
                        .build(),
                Attitude.builder()
                        .timeBootMs(1000L)
                        .roll((float) Math.toRadians(1.5))
                        .pitch((float) Math.toRadians(-2.0))
                        .yaw((float) Math.toRadians(90.0))
                        .build(),
                SysStatus.builder()
                        .voltageBattery(22400)
                        .currentBattery(1450)
                        .batteryRemaining(88)
                        .build(),
                BatteryStatus.builder()
                        .id(0)
                        .temperature(3250)
                        .batteryRemaining(88)
                        .build(),
                GpsRawInt.builder()
                        .fixType(GpsFixType.GPS_FIX_TYPE_3D_FIX)
                        .eph(85)
                        .satellitesVisible(16)
                        .build(),
                GlobalPositionInt.builder()
                        .timeBootMs(1010L)
                        .lat(107769000)
                        .lon(1067009000)
                        .alt(62500)
                        .relativeAlt(50000)
                        .vx(1200)
                        .vy(0)
                        .vz(-50)
                        .hdg(9000)
                        .build()
        );

        awaitCondition(() -> !receivedTelemetry.isEmpty(), 2000L);
        NormalizedTelemetryMessage msg = receivedTelemetry.getFirst();
        assertThat(msg.protocol()).isEqualTo("mavlink");
        assertThat(msg.droneId()).isEqualTo("drn-px4-1");
        assertThat(msg.latitude()).isCloseTo(10.7769, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(msg.longitude()).isCloseTo(106.7009, org.assertj.core.data.Offset.offset(1e-6));
        assertThat(msg.altitude()).isCloseTo(62.5, org.assertj.core.data.Offset.offset(0.01));
        assertThat(msg.altitudeAgl()).isCloseTo(50.0, org.assertj.core.data.Offset.offset(0.01));
        assertThat(msg.speed()).isCloseTo(12.0, org.assertj.core.data.Offset.offset(0.01));
        assertThat(msg.verticalSpeed()).isCloseTo(0.5, org.assertj.core.data.Offset.offset(0.01));
        assertThat(msg.batteryPercentage()).isEqualTo(88.0);
        assertThat(msg.batteryVoltage()).isCloseTo(22.4, org.assertj.core.data.Offset.offset(0.01));
        assertThat(msg.batteryTemperature()).isCloseTo(32.5, org.assertj.core.data.Offset.offset(0.01));
        assertThat(msg.gpsSatellites()).isEqualTo(16);
        assertThat(msg.gpsHdop()).isCloseTo(0.85, org.assertj.core.data.Offset.offset(0.01));
        assertThat(msg.flightMode()).isEqualTo("AUTO_LOITER");
        assertThat(msg.systemStatus()).isEqualTo("ACTIVE");
        assertThat(msg.armed()).isTrue();
        assertThat(adapter.isDeviceConnected("dev-px4-1")).isTrue();

        adapter.sendGcsHeartbeats();
        MavlinkMessage<?> gcsMsg = receiveNextAtMockPx4();
        assertThat(gcsMsg.getOriginSystemId()).isEqualTo(255);
        assertThat(gcsMsg.getPayload()).isInstanceOf(Heartbeat.class);
        Heartbeat gcsHb = (Heartbeat) gcsMsg.getPayload();
        assertThat(gcsHb.type().entry()).isEqualTo(MavType.MAV_TYPE_GCS);
    }

    @Test
    @DisplayName("Should dispatch TAKEOFF, GOTO (CommandInt), EMERGENCY_STOP and correlate COMMAND_ACK")
    void sendCommand_translatesToMavlinkAndCorrelatesAck() throws Exception {
        sendInitialHeartbeatAndPosition(false, 10.7769, 106.7009, 12500, 0);
        awaitCondition(() -> adapter.isDeviceConnected("dev-px4-1"), 2000L);

        boolean takeoffSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-tkof", "drn-px4-1", "flt-1", "takeoff", "{\"altitude\":30}", 2, 2000));
        assertThat(takeoffSent).isTrue();

        MavlinkMessage<?> armMsg = receiveNextAtMockPx4();
        assertThat(armMsg.getPayload()).isInstanceOf(CommandLong.class);
        CommandLong armCmd = (CommandLong) armMsg.getPayload();
        assertThat(armCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_COMPONENT_ARM_DISARM);
        assertThat(armCmd.param1()).isEqualTo(1.0f);

        MavlinkMessage<?> takeoffMsg = receiveNextAtMockPx4();
        assertThat(takeoffMsg.getPayload()).isInstanceOf(CommandLong.class);
        CommandLong tkofCmd = (CommandLong) takeoffMsg.getPayload();
        assertThat(tkofCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_TAKEOFF);
        assertThat(tkofCmd.param7()).isCloseTo(42.5f, org.assertj.core.data.Offset.offset(0.1f));

        sendFromMockPx4(CommandAck.builder()
                .command(MavCmd.MAV_CMD_NAV_TAKEOFF)
                .result(MavResult.MAV_RESULT_ACCEPTED)
                .build());
        awaitCondition(() -> receivedAcks.stream().anyMatch(a -> "cmd-tkof".equals(a.commandId())), 2000L);
        assertThat(receivedAcks.getFirst().status()).isEqualTo("COMPLETED");

        boolean gotoSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-goto", "drn-px4-1", "flt-1", "goto",
                "{\"latitude\":10.7795,\"longitude\":106.7040,\"altitude\":40,\"speed\":12}", 2, 2000));
        assertThat(gotoSent).isTrue();

        MavlinkMessage<?> gotoMsg = receiveNextAtMockPx4();
        assertThat(gotoMsg.getPayload()).isInstanceOf(CommandInt.class);
        CommandInt gotoCmd = (CommandInt) gotoMsg.getPayload();
        assertThat(gotoCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_REPOSITION);
        assertThat(gotoCmd.frame().entry()).isEqualTo(MavFrame.MAV_FRAME_GLOBAL_INT);
        assertThat(gotoCmd.x()).isEqualTo(107795000);
        assertThat(gotoCmd.y()).isEqualTo(1067040000);
        assertThat(gotoCmd.z()).isCloseTo(52.5f, org.assertj.core.data.Offset.offset(0.1f));

        sendFromMockPx4(CommandAck.builder()
                .command(MavCmd.MAV_CMD_DO_REPOSITION)
                .result(MavResult.MAV_RESULT_IN_PROGRESS)
                .build());
        awaitCondition(() -> receivedAcks.stream()
                .anyMatch(a -> "cmd-goto".equals(a.commandId()) && "EXECUTING".equals(a.status())), 2000L);

        boolean estopSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-estop", "drn-px4-1", "flt-1", "emergency_stop", null, 0, 500));
        assertThat(estopSent).isTrue();

        MavlinkMessage<?> estopMsg = receiveNextAtMockPx4();
        assertThat(estopMsg.getPayload()).isInstanceOf(CommandLong.class);
        CommandLong estopCmd = (CommandLong) estopMsg.getPayload();
        assertThat(estopCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_COMPONENT_ARM_DISARM);
        assertThat(estopCmd.param1()).isEqualTo(0.0f);
        assertThat(estopCmd.param2()).isEqualTo(21196.0f);
    }

    @Test
    @DisplayName("Should execute MAVLink Mission Upload handshake (MISSION_COUNT -> MISSION_REQUEST_INT -> MISSION_ITEM_INT -> MISSION_ACK)")
    void updateMission_performsMavlinkMissionUploadProtocol() throws Exception {
        sendInitialHeartbeatAndPosition(false, 10.7769, 106.7009, 12500, 0);
        awaitCondition(() -> adapter.isDeviceConnected("dev-px4-1"), 2000L);

        String missionJson = """
                {
                  "waypoints": [
                    {"latitude": 10.7769, "longitude": 106.7009, "altitude": 50.0},
                    {"latitude": 10.7850, "longitude": 106.7350, "altitude": 0.0}
                  ]
                }
                """;
        boolean started = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-msn", "drn-px4-1", "flt-1", "update_mission", missionJson, 3, 5000));
        assertThat(started).isTrue();

        MavlinkMessage<?> countMsg = receiveNextAtMockPx4();
        assertThat(countMsg.getPayload()).isInstanceOf(MissionCount.class);
        assertThat(((MissionCount) countMsg.getPayload()).count()).isEqualTo(2);

        sendFromMockPx4(MissionRequestInt.builder()
                .targetSystem(255).targetComponent(190).seq(0)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
        MavlinkMessage<?> item0Msg = receiveNextAtMockPx4();
        assertThat(item0Msg.getPayload()).isInstanceOf(MissionItemInt.class);
        MissionItemInt item0 = (MissionItemInt) item0Msg.getPayload();
        assertThat(item0.seq()).isZero();
        assertThat(item0.command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_TAKEOFF);
        assertThat(item0.frame().entry()).isEqualTo(MavFrame.MAV_FRAME_GLOBAL_RELATIVE_ALT_INT);

        sendFromMockPx4(MissionRequestInt.builder()
                .targetSystem(255).targetComponent(190).seq(1)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
        MavlinkMessage<?> item1Msg = receiveNextAtMockPx4();
        assertThat(item1Msg.getPayload()).isInstanceOf(MissionItemInt.class);
        MissionItemInt item1 = (MissionItemInt) item1Msg.getPayload();
        assertThat(item1.seq()).isEqualTo(1);
        assertThat(item1.command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_LAND);

        sendFromMockPx4(MissionAck.builder()
                .targetSystem(255).targetComponent(190)
                .type(MavMissionResult.MAV_MISSION_ACCEPTED)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());

        awaitCondition(() -> receivedAcks.stream()
                .anyMatch(a -> "cmd-msn".equals(a.commandId()) && "COMPLETED".equals(a.status())), 2000L);
    }

    private void sendInitialHeartbeatAndPosition(boolean armed, double lat, double lon, int altMslMm, int altAglMm)
            throws IOException {
        sendFromMockPx4(
                Heartbeat.builder()
                        .type(MavType.MAV_TYPE_QUADROTOR)
                        .autopilot(MavAutopilot.MAV_AUTOPILOT_PX4)
                        .baseMode(armed ? EnumValue.of(MavModeFlag.MAV_MODE_FLAG_SAFETY_ARMED) : EnumValue.create(0))
                        .customMode(((long) 4 << 16) | ((long) 3 << 24))
                        .systemStatus(MavState.MAV_STATE_STANDBY)
                        .mavlinkVersion(3)
                        .build(),
                GlobalPositionInt.builder()
                        .timeBootMs(500L)
                        .lat((int) Math.round(lat * 1e7))
                        .lon((int) Math.round(lon * 1e7))
                        .alt(altMslMm)
                        .relativeAlt(altAglMm)
                        .vx(0).vy(0).vz(0).hdg(0)
                        .build()
        );
    }

    private void sendFromMockPx4(Object... payloads) throws IOException {
        px4OutBuffer.reset();
        for (Object p : payloads) {
            px4OutConn.send2(1, 1, p);
        }
        byte[] bytes = px4OutBuffer.toByteArray();
        mockPx4Socket.send(new DatagramPacket(bytes, bytes.length, adapterAddress));
    }

    private MavlinkMessage<?> receiveNextAtMockPx4() throws IOException {
        byte[] buf = new byte[4096];
        DatagramPacket packet = new DatagramPacket(buf, buf.length);
        mockPx4Socket.receive(packet);
        MavlinkConnection rx = MavlinkConnection.create(
                new ByteArrayInputStream(packet.getData(), 0, packet.getLength()),
                OutputStream.nullOutputStream());
        List<MavlinkMessage<?>> list = new ArrayList<>();
        while (true) {
            try {
                MavlinkMessage<?> m = rx.next();
                if (m == null) {
                    break;
                }
                list.add(m);
            } catch (EOFException eof) {
                break;
            }
        }
        assertThat(list).isNotEmpty();
        return list.getFirst();
    }

    private static void awaitCondition(BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!condition.getAsBoolean() && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
