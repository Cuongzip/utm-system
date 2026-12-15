package com.utm.telemetrygw.connectivity.protocol.mavlink;

import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceType;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.model.OutboundDroneCommand;
import com.utm.telemetrygw.connectivity.domain.policy.MavlinkMissionGeometryPolicy;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProperties;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProtocolAdapter;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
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
import io.dronefleet.mavlink.common.MissionCurrent;
import io.dronefleet.mavlink.common.MissionItemInt;
import io.dronefleet.mavlink.common.MissionRequestInt;
import io.dronefleet.mavlink.common.RadioStatus;
import io.dronefleet.mavlink.common.Statustext;
import io.dronefleet.mavlink.common.SysStatus;
import io.dronefleet.mavlink.common.MavSeverity;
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
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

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

        adapter = new MavlinkProtocolAdapter(
                properties, deviceRegistrationRepository,
                new MessageNormalizerService(new TelemetryProtocolNormalizer()),
                new MavlinkMissionGeometryPolicy(), null, null, Clock.systemUTC());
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

    @Test
    @DisplayName("Should auto-configure cruise speed, switch to AUTO_MISSION and arm after auto-uploaded mission ACCEPTED")
    void uploadFlightMission_onMissionAccepted_autoStartsMissionAtCruiseSpeed() throws Exception {
        sendInitialHeartbeatAndPosition(false, 10.7769, 106.7009, 12500, 0);
        awaitCondition(() -> adapter.isDeviceConnected("dev-px4-1"), 2000L);

        List<double[]> waypoints = List.of(
                new double[]{10.7769, 106.7009, 20.0},
                new double[]{10.7772, 106.7021, 60.0},
                new double[]{10.7847, 106.7338, 60.0},
                new double[]{10.7850, 106.7350, 20.0},
                new double[]{10.7850, 106.7350, 0.0}
        );
        boolean started = adapter.uploadFlightMission("dev-px4-1", waypoints);
        assertThat(started).isTrue();

        CommandLong setHomeCmd = (CommandLong) receiveNextAtMockPx4().getPayload();
        assertThat(setHomeCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_SET_HOME);
        assertThat(setHomeCmd.param1()).isEqualTo(0.0f);
        assertThat(setHomeCmd.param5()).isCloseTo(10.7769f, org.assertj.core.data.Offset.offset(0.0002f));
        assertThat(setHomeCmd.param6()).isCloseTo(106.7009f, org.assertj.core.data.Offset.offset(0.0002f));

        MavlinkMessage<?> countMsg = receiveNextAtMockPx4();
        assertThat(countMsg.getPayload()).isInstanceOf(MissionCount.class);
        assertThat(((MissionCount) countMsg.getPayload()).count()).isEqualTo(7);

        List<MissionItemInt> uploadedItems = new ArrayList<>();
        for (int seq = 0; seq < 7; seq++) {
            sendFromMockPx4(MissionRequestInt.builder()
                    .targetSystem(255).targetComponent(190).seq(seq)
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
            MavlinkMessage<?> itemMsg = receiveNextAtMockPx4();
            assertThat(itemMsg.getPayload()).isInstanceOf(MissionItemInt.class);
            uploadedItems.add((MissionItemInt) itemMsg.getPayload());
        }
        assertThat(uploadedItems.get(3).command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(uploadedItems.get(3).frame().entry()).isEqualTo(MavFrame.MAV_FRAME_MISSION);
        assertThat(uploadedItems.get(3).param1()).isEqualTo(1.0f);
        assertThat(uploadedItems.get(3).param2()).isBetween(3.5f, 5.5f);
        assertThat(uploadedItems.get(3).param3()).isEqualTo(-1.0f);
        assertThat(uploadedItems.get(6).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_LAND);

        sendFromMockPx4(MissionAck.builder()
                .targetSystem(255).targetComponent(190)
                .type(MavMissionResult.MAV_MISSION_ACCEPTED)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());

        MavlinkMessage<?> speedMsg = receiveNextAtMockPx4();
        assertThat(speedMsg.getPayload()).isInstanceOf(CommandLong.class);
        CommandLong speedCmd = (CommandLong) speedMsg.getPayload();
        assertThat(speedCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(speedCmd.param2()).isEqualTo(15.0f);

        MavlinkMessage<?> modeMsg = receiveNextAtMockPx4();
        assertThat(modeMsg.getPayload()).isInstanceOf(CommandLong.class);
        CommandLong modeCmd = (CommandLong) modeMsg.getPayload();
        assertThat(modeCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_SET_MODE);
        assertThat(modeCmd.param1()).isEqualTo(1.0f);
        assertThat(modeCmd.param2()).isEqualTo(4.0f);
        assertThat(modeCmd.param3()).isEqualTo(4.0f);

        MavlinkMessage<?> armMsg = receiveNextAtMockPx4();
        assertThat(armMsg.getPayload()).isInstanceOf(CommandLong.class);
        CommandLong armCmd = (CommandLong) armMsg.getPayload();
        assertThat(armCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_COMPONENT_ARM_DISARM);
        assertThat(armCmd.param1()).isEqualTo(1.0f);
    }

    @Test
    @DisplayName("SET_ALTITUDE on airborne mission updates remaining cruise altitudes without NAV_TAKEOFF and resumes AUTO_MISSION")
    void setAltitude_whileOnActiveMission_reuploadsRemainingAndResumesAutoMission() throws Exception {
        sendInitialHeartbeatAndPosition(true, 10.7769, 106.7009, 12500, 20000);
        awaitCondition(() -> adapter.isDeviceConnected("dev-px4-1"), 2000L);

        List<double[]> waypoints = List.of(
                new double[]{10.7769, 106.7009, 20.0},
                new double[]{10.7790, 106.7100, 120.0},
                new double[]{10.7840, 106.7300, 120.0},
                new double[]{10.7850, 106.7350, 20.0},
                new double[]{10.7850, 106.7350, 0.0}
        );
        assertThat(adapter.uploadFlightMission("dev-px4-1", waypoints)).isTrue();
        drainSetHomeCommand();
        completeMissionUploadHandshake(7, MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        drainMissionStartCommands();

        int beforeTelCount = receivedTelemetry.size();
        sendFromMockPx4(
                MissionCurrent.builder().seq(2).build(),
                Heartbeat.builder()
                        .type(MavType.MAV_TYPE_QUADROTOR)
                        .autopilot(MavAutopilot.MAV_AUTOPILOT_PX4)
                        .baseMode(EnumValue.of(MavModeFlag.MAV_MODE_FLAG_SAFETY_ARMED))
                        .customMode(((long) 4 << 16) | ((long) 4 << 24))
                        .systemStatus(MavState.MAV_STATE_ACTIVE)
                        .mavlinkVersion(3)
                        .build(),
                GlobalPositionInt.builder()
                        .timeBootMs(600L)
                        .lat((int) Math.round(10.7805 * 1e7))
                        .lon((int) Math.round(106.7150 * 1e7))
                        .alt(132500)
                        .relativeAlt(120000)
                        .vx(0).vy(0).vz(0).hdg(0)
                        .build()
        );
        awaitCondition(() -> receivedTelemetry.size() > beforeTelCount, 2000L);

        boolean speedSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-spd", "drn-px4-1", "flt-1", "configure", "{\"targetSpeedMps\": 11.5}", 3, 5000));
        assertThat(speedSent).isTrue();
        CommandLong spdCmd = (CommandLong) receiveNextAtMockPx4().getPayload();
        assertThat(spdCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(spdCmd.param2()).isCloseTo(11.5f, org.assertj.core.data.Offset.offset(0.01f));

        boolean altSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-alt", "drn-px4-1", "flt-1", "set_altitude", "{\"targetAltitude\": 80}", 2, 2000));
        assertThat(altSent).isTrue();

        MissionCount count = (MissionCount) receiveNextAtMockPx4().getPayload();
        assertThat(count.count()).isEqualTo(3);

        List<MissionItemInt> uploaded = new ArrayList<>();
        for (int seq = 0; seq < 3; seq++) {
            sendFromMockPx4(MissionRequestInt.builder()
                    .targetSystem(255).targetComponent(190).seq(seq)
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
            uploaded.add((MissionItemInt) receiveNextAtMockPx4().getPayload());
        }
        assertThat(uploaded.get(0).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(uploaded.get(0).z()).isCloseTo(80.0f, org.assertj.core.data.Offset.offset(0.1f));
        assertThat(uploaded.get(1).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(uploaded.get(1).z()).isCloseTo(20.0f, org.assertj.core.data.Offset.offset(0.1f));
        assertThat(uploaded.get(2).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_LAND);
        assertThat(uploaded.get(2).z()).isCloseTo(0.0f, org.assertj.core.data.Offset.offset(0.1f));

        sendFromMockPx4(MissionAck.builder()
                .targetSystem(255).targetComponent(190)
                .type(MavMissionResult.MAV_MISSION_ACCEPTED)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());

        CommandLong resumeSpd = (CommandLong) receiveNextAtMockPx4().getPayload();
        assertThat(resumeSpd.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(resumeSpd.param2()).isCloseTo(11.5f, org.assertj.core.data.Offset.offset(0.01f));

        CommandLong modeCmd = (CommandLong) receiveNextAtMockPx4().getPayload();
        assertThat(modeCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_SET_MODE);
        assertThat(modeCmd.param2()).isEqualTo(4.0f);
        assertThat(modeCmd.param3()).isEqualTo(4.0f);

        awaitCondition(() -> receivedAcks.stream()
                .anyMatch(a -> "cmd-alt".equals(a.commandId()) && "COMPLETED".equals(a.status())), 2000L);
    }

    @Test
    @DisplayName("Divert GOTO with targetHubId uploads landing mission and RESUME after Tactical GOTO rejoins forward waypoints")
    void divertGotoAndResumeAfterTacticalGoto_behavePerFlightOperationsSpec() throws Exception {
        sendInitialHeartbeatAndPosition(true, 10.7769, 106.7009, 12500, 0);
        awaitCondition(() -> adapter.isDeviceConnected("dev-px4-1"), 2000L);

        List<double[]> waypoints = List.of(
                new double[]{10.7769, 106.7009, 20.0},
                new double[]{10.7790, 106.7100, 120.0},
                new double[]{10.7820, 106.7220, 120.0},
                new double[]{10.7850, 106.7350, 20.0},
                new double[]{10.7850, 106.7350, 0.0}
        );
        assertThat(adapter.uploadFlightMission("dev-px4-1", waypoints)).isTrue();
        drainSetHomeCommand();
        completeMissionUploadHandshake(5, MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        drainMissionStartCommands();

        int beforeDivertTel = receivedTelemetry.size();
        sendInitialHeartbeatAndPosition(true, 10.7805, 106.7160, 132500, 120000);
        awaitCondition(() -> receivedTelemetry.size() > beforeDivertTel, 2000L);

        boolean tacticalSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-tactical-goto", "drn-px4-1", "flt-1", "goto",
                "{\"latitude\": 10.7810, \"longitude\": 106.7170, \"altitude\": 90}", 2, 2000));
        assertThat(tacticalSent).isTrue();
        CommandInt reposCmd = (CommandInt) receiveNextAtMockPx4().getPayload();
        assertThat(reposCmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_REPOSITION);

        boolean resumeSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-resume", "drn-px4-1", "flt-1", "resume", null, 2, 2000));
        assertThat(resumeSent).isTrue();

        MissionCount rejoinCount = (MissionCount) receiveNextAtMockPx4().getPayload();
        assertThat(rejoinCount.count()).isEqualTo(3);

        List<MissionItemInt> rejoined = new ArrayList<>();
        for (int seq = 0; seq < 3; seq++) {
            sendFromMockPx4(MissionRequestInt.builder()
                    .targetSystem(255).targetComponent(190).seq(seq)
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
            rejoined.add((MissionItemInt) receiveNextAtMockPx4().getPayload());
        }
        assertThat(rejoined.get(0).x()).isEqualTo(107820000);
        assertThat(rejoined.get(0).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(rejoined.get(2).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_LAND);

        sendFromMockPx4(MissionAck.builder()
                .targetSystem(255).targetComponent(190)
                .type(MavMissionResult.MAV_MISSION_ACCEPTED)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
        drainMissionStartCommands();
        awaitCondition(() -> receivedAcks.stream()
                .anyMatch(a -> "cmd-resume".equals(a.commandId()) && "COMPLETED".equals(a.status())), 2000L);

        boolean divertSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-divert", "drn-px4-1", "flt-1", "goto",
                "{\"latitude\": 10.7700, \"longitude\": 106.7100, \"altitude\": 80, \"targetHubId\": \"hub-alt\"}", 2, 2000));
        assertThat(divertSent).isTrue();
        MissionCount divertCount = (MissionCount) receiveNextAtMockPx4().getPayload();
        assertThat(divertCount.count()).isEqualTo(5);
        List<MissionItemInt> divertItems = new ArrayList<>();
        for (int seq = 0; seq < 5; seq++) {
            sendFromMockPx4(MissionRequestInt.builder()
                    .targetSystem(255).targetComponent(190).seq(seq)
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
            divertItems.add((MissionItemInt) receiveNextAtMockPx4().getPayload());
        }
        assertThat(divertItems.get(0).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(divertItems.get(1).command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(divertItems.get(1).param2()).isCloseTo(4.5f, org.assertj.core.data.Offset.offset(0.2f));
        assertThat(divertItems.get(2).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(divertItems.get(4).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_LAND);
        sendFromMockPx4(MissionAck.builder()
                .targetSystem(255).targetComponent(190)
                .type(MavMissionResult.MAV_MISSION_ACCEPTED)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
        drainMissionStartCommands();
        awaitCondition(() -> receivedAcks.stream()
                .anyMatch(a -> "cmd-divert".equals(a.commandId()) && "COMPLETED".equals(a.status())), 2000L);

        adapter.clearFlightMission("dev-px4-1");
    }

    @Test
    @DisplayName("RTL/RTH uploads landing mission toward flight Departure Hub instead of stale onboard PX4 HOME_POSITION")
    void rtlCommand_afterMissionUpload_returnsToDepartureHubAndLands() throws Exception {
        sendInitialHeartbeatAndPosition(true, 10.7850, 106.7350, 12500, 0);
        awaitCondition(() -> adapter.isDeviceConnected("dev-px4-1"), 2000L);

        List<double[]> waypoints = List.of(
                new double[]{10.7850, 106.7350, 20.0},
                new double[]{10.7985, 106.7042, 120.0},
                new double[]{10.8185, 106.6588, 20.0},
                new double[]{10.8185, 106.6588, 0.0}
        );
        assertThat(adapter.uploadFlightMission("dev-px4-1", waypoints)).isTrue();
        CommandLong initSetHome = (CommandLong) receiveNextAtMockPx4().getPayload();
        assertThat(initSetHome.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_SET_HOME);
        assertThat(initSetHome.param5()).isCloseTo(10.7850f, org.assertj.core.data.Offset.offset(0.0002f));
        assertThat(initSetHome.param6()).isCloseTo(106.7350f, org.assertj.core.data.Offset.offset(0.0002f));
        completeMissionUploadHandshake(4, MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        drainMissionStartCommands();

        int beforeRtlTel = receivedTelemetry.size();
        sendInitialHeartbeatAndPosition(true, 10.7985, 106.7042, 132500, 120000);
        awaitCondition(() -> receivedTelemetry.size() > beforeRtlTel, 2000L);

        boolean rtlSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-rth-dep", "drn-px4-1", "flt-c58g", "rtl", null, 1, 2000));
        assertThat(rtlSent).isTrue();

        CommandLong rtlSetHome = (CommandLong) receiveNextAtMockPx4().getPayload();
        assertThat(rtlSetHome.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_SET_HOME);
        assertThat(rtlSetHome.param5()).isCloseTo(10.7850f, org.assertj.core.data.Offset.offset(0.0002f));
        assertThat(rtlSetHome.param6()).isCloseTo(106.7350f, org.assertj.core.data.Offset.offset(0.0002f));

        MissionCount rthCount = (MissionCount) receiveNextAtMockPx4().getPayload();
        assertThat(rthCount.count()).isEqualTo(5);

        List<MissionItemInt> rthItems = new ArrayList<>();
        for (int seq = 0; seq < 5; seq++) {
            sendFromMockPx4(MissionRequestInt.builder()
                    .targetSystem(255).targetComponent(190).seq(seq)
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
            rthItems.add((MissionItemInt) receiveNextAtMockPx4().getPayload());
        }
        assertThat(rthItems.get(0).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(rthItems.get(0).z()).isCloseTo(120.0f, org.assertj.core.data.Offset.offset(0.5f));
        assertThat(rthItems.get(1).command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(rthItems.get(1).param2()).isCloseTo(4.5f, org.assertj.core.data.Offset.offset(0.2f));
        assertThat(rthItems.get(2).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(rthItems.get(2).z()).isCloseTo(120.0f, org.assertj.core.data.Offset.offset(0.5f));
        assertThat(rthItems.get(3).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(rthItems.get(3).x()).isEqualTo(107850000);
        assertThat(rthItems.get(3).y()).isEqualTo(1067350000);
        assertThat(rthItems.get(4).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_LAND);
        assertThat(rthItems.get(4).x()).isEqualTo(107850000);
        assertThat(rthItems.get(4).y()).isEqualTo(1067350000);

        sendFromMockPx4(MissionAck.builder()
                .targetSystem(255).targetComponent(190)
                .type(MavMissionResult.MAV_MISSION_ACCEPTED)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
        drainMissionStartCommands();

        awaitCondition(() -> receivedAcks.stream()
                .anyMatch(a -> "cmd-rth-dep".equals(a.commandId()) && "COMPLETED".equals(a.status())), 2000L);
    }

    @Test
    @DisplayName("RTL falls back to MAV_CMD_NAV_RETURN_TO_LAUNCH when no departure home or params exist")
    void rtlCommand_withoutMissionOrParams_fallsBackToNavReturnToLaunch() throws Exception {
        sendInitialHeartbeatAndPosition(true, 10.7769, 106.7009, 62500, 50000);
        awaitCondition(() -> adapter.isDeviceConnected("dev-px4-1"), 2000L);

        boolean rtlSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-rth-fallback", "drn-px4-1", "flt-fallback", "rtl", null, 1, 2000));
        assertThat(rtlSent).isTrue();

        CommandLong cmd = (CommandLong) receiveNextAtMockPx4().getPayload();
        assertThat(cmd.command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_RETURN_TO_LAUNCH);
    }

    @Test
    @DisplayName("RTL with explicit commanded waypoints uploads exact backtrack corridor and NAV_LAND to PX4")
    void rtlCommand_withExplicitCommandedWaypoints_uploadsExactCorridor() throws Exception {
        sendInitialHeartbeatAndPosition(true, 10.7760, 106.7120, 132500, 120000);
        awaitCondition(() -> adapter.isDeviceConnected("dev-px4-1"), 2000L);

        String params = """
                {
                  "source": "flight-rth",
                  "rthMode": "BACKTRACK",
                  "latitude": 10.7700,
                  "longitude": 106.7000,
                  "altitude": 120.0,
                  "waypoints": [
                    {"lat": 10.7700, "lon": 106.7120, "alt": 120.0},
                    {"lat": 10.7700, "lon": 106.7030, "alt": 120.0},
                    {"lat": 10.7700, "lon": 106.7000, "alt": 20.0},
                    {"lat": 10.7700, "lon": 106.7000, "alt": 0.0}
                  ]
                }
                """;
        boolean rtlSent = adapter.sendCommand("dev-px4-1", new OutboundDroneCommand(
                "cmd-rth-wps", "drn-px4-1", "flt-wps", "rtl", params, 1, 2000));
        assertThat(rtlSent).isTrue();

        drainSetHomeCommand();
        MissionCount count = (MissionCount) receiveNextAtMockPx4().getPayload();
        assertThat(count.count()).isEqualTo(6);

        List<MissionItemInt> items = new ArrayList<>();
        for (int seq = 0; seq < 6; seq++) {
            sendFromMockPx4(MissionRequestInt.builder()
                    .targetSystem(255).targetComponent(190).seq(seq)
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
            items.add((MissionItemInt) receiveNextAtMockPx4().getPayload());
        }
        assertThat(items.get(0).x()).isEqualTo(107700000);
        assertThat(items.get(0).y()).isEqualTo(1067120000);
        assertThat(items.get(1).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(items.get(1).x()).isEqualTo(107700000);
        assertThat(items.get(1).y()).isBetween(1067032000, 1067042000);
        assertThat(items.get(1).z()).isCloseTo(120.0f, org.assertj.core.data.Offset.offset(0.1f));
        assertThat(items.get(2).command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(items.get(2).frame().entry()).isEqualTo(MavFrame.MAV_FRAME_MISSION);
        assertThat(items.get(2).param1()).isEqualTo(1.0f);
        assertThat(items.get(2).param2()).isCloseTo(4.4f, org.assertj.core.data.Offset.offset(0.2f));
        assertThat(items.get(2).param3()).isEqualTo(-1.0f);
        assertThat(items.get(3).y()).isEqualTo(1067030000);
        assertThat(items.get(4).z()).isCloseTo(20.0f, org.assertj.core.data.Offset.offset(0.1f));
        assertThat(items.get(5).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_LAND);
        assertThat(items.get(5).z()).isCloseTo(0.0f, org.assertj.core.data.Offset.offset(0.1f));
    }

    @Test
    @DisplayName("Pre-TOD deceleration handles short incoming legs without extra split and restores cruise speed after mid-route descent")
    void missionUpload_shortIncomingLegAndMidRouteDescent_deceleratesBeforeTodAndRestoresCruiseSpeed() throws Exception {
        sendInitialHeartbeatAndPosition(true, 10.7800, 106.7000, 132500, 120000);
        awaitCondition(() -> adapter.isDeviceConnected("dev-px4-1"), 2000L);

        // Short incoming leg (~33m) into steep mid-route descent (120m -> 60m over 200m), then 2km level cruise at 60m.
        List<double[]> midRouteDescentMission = List.of(
                new double[]{10.7800, 106.7000, 120.0},
                new double[]{10.7803, 106.7000, 120.0},
                new double[]{10.7821, 106.7000, 60.0},
                new double[]{10.8000, 106.7000, 60.0}
        );
        assertThat(adapter.uploadFlightMission("dev-px4-1", midRouteDescentMission)).isTrue();
        drainSetHomeCommand();

        MissionCount count = (MissionCount) receiveNextAtMockPx4().getPayload();
        assertThat(count.count()).isEqualTo(6);

        List<MissionItemInt> items = new ArrayList<>();
        for (int seq = 0; seq < 6; seq++) {
            sendFromMockPx4(MissionRequestInt.builder()
                    .targetSystem(255).targetComponent(190).seq(seq)
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
            items.add((MissionItemInt) receiveNextAtMockPx4().getPayload());
        }
        assertThat(items.get(0).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(items.get(1).command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(items.get(1).param2()).isBetween(4.0f, 5.0f);
        assertThat(items.get(2).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(items.get(2).z()).isCloseTo(120.0f, org.assertj.core.data.Offset.offset(0.1f));
        assertThat(items.get(3).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(items.get(3).z()).isCloseTo(60.0f, org.assertj.core.data.Offset.offset(0.1f));
        assertThat(items.get(4).command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(items.get(4).param2()).isCloseTo(15.0f, org.assertj.core.data.Offset.offset(0.1f));
        assertThat(items.get(5).command().entry()).isEqualTo(MavCmd.MAV_CMD_NAV_WAYPOINT);
        assertThat(items.get(5).z()).isCloseTo(60.0f, org.assertj.core.data.Offset.offset(0.1f));
    }

    @Test
    @DisplayName("Reuses single MavlinkConnection parser across datagrams, parses RadioStatus RSSI, isolates primary battery pack id=0, and expires stale sensors/warnings")
    void rxParserReuse_radioRssi_primaryBatteryIsolation_andSensorStatusTtl() throws Exception {
        AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-07T11:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return nowRef.get();
            }
        };
        adapter.setClock(mutableClock);

        sendFromMockPx4(
                Heartbeat.builder()
                        .type(MavType.MAV_TYPE_QUADROTOR)
                        .autopilot(MavAutopilot.MAV_AUTOPILOT_PX4)
                        .baseMode(EnumValue.create(128))
                        .customMode(((long) 4 << 16) | ((long) 4 << 24))
                        .systemStatus(MavState.MAV_STATE_ACTIVE)
                        .mavlinkVersion(3)
                        .build(),
                Attitude.builder()
                        .timeBootMs(1000L)
                        .roll((float) Math.toRadians(2.0))
                        .pitch((float) Math.toRadians(-1.0))
                        .yaw((float) Math.toRadians(180.0))
                        .build(),
                BatteryStatus.builder()
                        .id(0)
                        .temperature(3100)
                        .batteryRemaining(82)
                        .build(),
                BatteryStatus.builder()
                        .id(1)
                        .temperature(5900)
                        .batteryRemaining(14)
                        .build(),
                RadioStatus.builder()
                        .rssi(190)
                        .build(),
                GpsRawInt.builder()
                        .fixType(GpsFixType.GPS_FIX_TYPE_3D_FIX)
                        .eph(95)
                        .satellitesVisible(15)
                        .build(),
                Statustext.builder()
                        .severity(MavSeverity.MAV_SEVERITY_WARNING)
                        .text("HIGH_WIND_GUST")
                        .build(),
                GlobalPositionInt.builder()
                        .timeBootMs(1010L)
                        .lat(107769000)
                        .lon(1067009000)
                        .alt(60000)
                        .relativeAlt(50000)
                        .vx(1000)
                        .vy(0)
                        .vz(0)
                        .hdg(18000)
                        .build()
        );

        awaitCondition(() -> receivedTelemetry.size() >= 1, 2000L);
        NormalizedTelemetryMessage first = receivedTelemetry.getLast();
        assertThat(first.batteryPercentage()).isEqualTo(82.0);
        assertThat(first.batteryTemperature()).isCloseTo(31.0, org.assertj.core.data.Offset.offset(0.01));
        assertThat(first.signalStrength()).isCloseTo((190.0 / 254.0) * 100.0, org.assertj.core.data.Offset.offset(0.05));
        assertThat(first.gpsSatellites()).isEqualTo(15);
        assertThat(first.warnings()).containsExactly("HIGH_WIND_GUST");

        nowRef.set(nowRef.get().plusSeconds(6));
        int countBeforeStale = receivedTelemetry.size();
        sendFromMockPx4(
                GlobalPositionInt.builder()
                        .timeBootMs(7010L)
                        .lat(107770000)
                        .lon(1067010000)
                        .alt(60000)
                        .relativeAlt(50000)
                        .vx(1000)
                        .vy(0)
                        .vz(0)
                        .hdg(18000)
                        .build()
        );
        awaitCondition(() -> receivedTelemetry.size() > countBeforeStale, 2000L);
        NormalizedTelemetryMessage staleSensors = receivedTelemetry.getLast();
        assertThat(staleSensors.pitch()).isNull();
        assertThat(staleSensors.roll()).isNull();
        assertThat(staleSensors.batteryPercentage()).isNull();
        assertThat(staleSensors.gpsSatellites()).isNull();
        assertThat(staleSensors.signalStrength()).isNull();
        assertThat(staleSensors.warnings()).containsExactly("HIGH_WIND_GUST");

        nowRef.set(nowRef.get().plusSeconds(26));
        int countBeforeExpiredWarn = receivedTelemetry.size();
        sendFromMockPx4(
                GlobalPositionInt.builder()
                        .timeBootMs(33010L)
                        .lat(107771000)
                        .lon(1067011000)
                        .alt(60000)
                        .relativeAlt(50000)
                        .vx(1000)
                        .vy(0)
                        .vz(0)
                        .hdg(18000)
                        .build()
        );
        awaitCondition(() -> receivedTelemetry.size() > countBeforeExpiredWarn, 2000L);
        NormalizedTelemetryMessage expiredWarn = receivedTelemetry.getLast();
        assertThat(expiredWarn.warnings()).isNull();
        assertThat(adapter.getRxParserCreationCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("Should emit connected once on OFFLINE->ONLINE, skip repeated ONLINE heartbeats, and emit disconnected once on peer timeout")
    void mavlinkConnectionTransitions_emitOutboxEventsOnlyOnActualStateChanges() throws Exception {
        ConnectivityDeviceEventPublisher eventPublisher = mock(ConnectivityDeviceEventPublisher.class);
        MavlinkProperties props = new MavlinkProperties();
        props.setEnabled(true);
        props.setUdpPort(0);
        props.setGcsSystemId(255);
        props.setGcsComponentId(190);
        props.setPeerTimeoutSeconds(15);

        MavlinkProtocolAdapter publisherAdapter = new MavlinkProtocolAdapter(
                props, deviceRegistrationRepository,
                new MessageNormalizerService(new TelemetryProtocolNormalizer()),
                new MavlinkMissionGeometryPolicy(), eventPublisher, null, Clock.systemUTC());
        AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-13T10:00:00Z"));
        publisherAdapter.setClock(new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return nowRef.get();
            }
        });
        publisherAdapter.startOnPort(0);
        try {
            InetSocketAddress target = new InetSocketAddress("127.0.0.1", publisherAdapter.getBoundPort());
            Heartbeat hb = Heartbeat.builder()
                    .type(MavType.MAV_TYPE_QUADROTOR)
                    .autopilot(MavAutopilot.MAV_AUTOPILOT_PX4)
                    .baseMode(EnumValue.create(0))
                    .customMode(0L)
                    .systemStatus(MavState.MAV_STATE_STANDBY)
                    .mavlinkVersion(3)
                    .build();

            px4OutBuffer.reset();
            px4OutConn.send2(1, 1, hb);
            mockPx4Socket.send(new DatagramPacket(px4OutBuffer.toByteArray(), px4OutBuffer.size(), target));

            awaitCondition(() -> px4Device.getConnectionStatus() == DeviceConnectionStatus.ONLINE, 2000L);
            verify(eventPublisher, times(1)).publishDeviceConnected(px4Device);
            verify(eventPublisher, never()).publishDeviceDisconnected(any());

            nowRef.set(nowRef.get().plusSeconds(2));
            px4OutBuffer.reset();
            px4OutConn.send2(1, 1, hb);
            mockPx4Socket.send(new DatagramPacket(px4OutBuffer.toByteArray(), px4OutBuffer.size(), target));
            Thread.sleep(100L);

            verify(eventPublisher, times(1)).publishDeviceConnected(px4Device);

            nowRef.set(nowRef.get().plusSeconds(20));
            publisherAdapter.sweepStalePeers();

            assertThat(px4Device.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.OFFLINE);
            verify(eventPublisher, times(1)).publishDeviceDisconnected(px4Device);
        } finally {
            publisherAdapter.shutdown();
        }
    }

    private void drainSetHomeCommand() throws IOException {
        CommandLong setHome = (CommandLong) receiveNextAtMockPx4().getPayload();
        assertThat(setHome.command().entry()).isEqualTo(MavCmd.MAV_CMD_DO_SET_HOME);
    }

    private void completeMissionUploadHandshake(int itemCount, MavCmd ignored) throws IOException {
        MissionCount count = (MissionCount) receiveNextAtMockPx4().getPayload();
        assertThat(count.count()).isEqualTo(itemCount);
        for (int seq = 0; seq < itemCount; seq++) {
            sendFromMockPx4(MissionRequestInt.builder()
                    .targetSystem(255).targetComponent(190).seq(seq)
                    .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
            assertThat(receiveNextAtMockPx4().getPayload()).isInstanceOf(MissionItemInt.class);
        }
        sendFromMockPx4(MissionAck.builder()
                .targetSystem(255).targetComponent(190)
                .type(MavMissionResult.MAV_MISSION_ACCEPTED)
                .missionType(MavMissionType.MAV_MISSION_TYPE_MISSION).build());
    }

    private void drainMissionStartCommands() throws IOException {
        assertThat(((CommandLong) receiveNextAtMockPx4().getPayload()).command().entry())
                .isEqualTo(MavCmd.MAV_CMD_DO_CHANGE_SPEED);
        assertThat(((CommandLong) receiveNextAtMockPx4().getPayload()).command().entry())
                .isEqualTo(MavCmd.MAV_CMD_DO_SET_MODE);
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
