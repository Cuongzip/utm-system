package com.utm.telemetrygw;

import com.utm.telemetrygw.connectivity.application.CommandRouterService;
import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.application.ProtocolGatewayService;
import com.utm.telemetrygw.connectivity.application.TelemetryForwardingCoordinator;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy;
import com.utm.telemetrygw.connectivity.domain.policy.MavlinkMissionGeometryPolicy;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityFlightProjectionHandler;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProperties;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProtocolAdapter;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.connectivity.infrastructure.ws.DeviceHandshakeInterceptor;
import com.utm.telemetrygw.connectivity.infrastructure.ws.DeviceWebSocketConfig;
import com.utm.telemetrygw.connectivity.infrastructure.ws.WebSocketProtocolAdapter;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestCommand;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestPort;
import com.utm.telemetrygw.telemetry.application.TelemetryIngestPortImpl;
import com.utm.telemetrygw.telemetry.application.TelemetryServiceImpl;
import com.utm.telemetrygw.telemetry.domain.policy.AstmTelemetryNormalizationPolicy;
import com.utm.telemetrygw.telemetry.infrastructure.cache.RedisTelemetryLatestStore;
import com.utm.telemetrygw.telemetry.infrastructure.mapper.TelemetryMapper;
import com.utm.telemetrygw.telemetry.infrastructure.messaging.TelemetryEventPublisher;
import com.utm.telemetrygw.telemetry.infrastructure.persistence.entity.TelemetryRecord;
import com.utm.telemetrygw.telemetry.infrastructure.persistence.repository.TelemetryRecordRepository;
import io.dronefleet.mavlink.MavlinkConnection;
import io.dronefleet.mavlink.common.GlobalPositionInt;
import io.dronefleet.mavlink.minimal.Heartbeat;
import io.dronefleet.mavlink.minimal.MavAutopilot;
import io.dronefleet.mavlink.minimal.MavModeFlag;
import io.dronefleet.mavlink.minimal.MavState;
import io.dronefleet.mavlink.minimal.MavType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.socket.config.annotation.ServletWebSocketHandlerRegistry;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistration;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Integration Smoke Tests: In-Process Connectivity->Telemetry Ingest, MAVLink v2 UDP & WS Precedence")
class TelemetryGatewayInProcessIngestTest {

    @Test
    @DisplayName("MAVLink v2 UDP loopback packet ingests in-process into TelemetryService with zero HTTP hop")
    @SuppressWarnings("unchecked")
    void mavlinkUdpLoopback_ingestsDirectlyIntoTelemetryServiceInProcess() throws Exception {
        DeviceRegistrationRepository deviceRepo = mock(DeviceRegistrationRepository.class);
        TelemetryRecordRepository telemetryRepo = mock(TelemetryRecordRepository.class);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        KafkaTemplate<String, Object> kafkaTemplate = mock(KafkaTemplate.class);
        ConnectivityFlightProjectionHandler flightProjection = mock(ConnectivityFlightProjectionHandler.class);

        DeviceRegistration px4Device = DeviceRegistration.builder()
                .id("dev-px4-loopback")
                .droneId("drn-px4-loopback")
                .deviceIdentifier("PX4-1")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .connectionStatus(DeviceConnectionStatus.ONLINE)
                .telemetryMode(TelemetryMode.NORMAL)
                .build();
        when(deviceRepo.findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED))
                .thenReturn(List.of(px4Device));
        when(deviceRepo.findById("dev-px4-loopback")).thenReturn(Optional.of(px4Device));
        when(flightProjection.findActiveFlightIdByDroneId("drn-px4-loopback"))
                .thenReturn(Optional.of("flt-px4-loopback"));
        when(telemetryRepo.save(any(TelemetryRecord.class))).thenAnswer(inv -> {
            TelemetryRecord rec = inv.getArgument(0);
            rec.setId("tel-rec-loopback-1");
            return rec;
        });

        TelemetryMapper telemetryMapper = Mappers.getMapper(TelemetryMapper.class);
        RedisTelemetryLatestStore latestStore = new RedisTelemetryLatestStore(null, null);
        TelemetryEventPublisher eventPublisher = new TelemetryEventPublisher(
                messagingTemplate, kafkaTemplate, "utm.telemetry.ingest");
        TelemetryServiceImpl telemetryService = new TelemetryServiceImpl(
                telemetryRepo, telemetryMapper, new AstmTelemetryNormalizationPolicy(), latestStore, eventPublisher);
        TelemetryIngestPort ingestPort = new TelemetryIngestPortImpl(telemetryService);

        MavlinkProperties mavlinkProperties = new MavlinkProperties();
        mavlinkProperties.setEnabled(true);
        mavlinkProperties.setUdpPort(0);
        mavlinkProperties.setTelemetryMinIntervalMs(10L);

        MessageNormalizerService normalizer = new MessageNormalizerService(new TelemetryProtocolNormalizer());
        MavlinkProtocolAdapter mavlinkAdapter = new MavlinkProtocolAdapter(
                mavlinkProperties, deviceRepo, normalizer, new MavlinkMissionGeometryPolicy(),
                null, null, Clock.systemUTC());
        TelemetryForwardingCoordinator coordinator = new TelemetryForwardingCoordinator(
                deviceRepo, ingestPort, flightProjection, normalizer, mavlinkProperties,
                new AdaptiveRatePolicy(), null, null);
        ProtocolGatewayService gateway = new ProtocolGatewayService(
                List.of(mavlinkAdapter), deviceRepo, flightProjection, mavlinkProperties,
                (ObjectProvider<CommandRouterService>) mock(ObjectProvider.class), coordinator);

        gateway.registerAdapters();
        mavlinkAdapter.startOnPort(0);

        try (DatagramSocket sitlSocket = new DatagramSocket(0)) {
            int gatewayPort = mavlinkAdapter.getBoundPort();
            assertThat(gatewayPort).isPositive();

            byte[] heartbeatFrame = encodeMavlinkV2(1, 1, Heartbeat.builder()
                    .type(MavType.MAV_TYPE_QUADROTOR)
                    .autopilot(MavAutopilot.MAV_AUTOPILOT_PX4)
                    .baseMode(MavModeFlag.MAV_MODE_FLAG_SAFETY_ARMED)
                    .customMode((4L << 16) | (4L << 24))
                    .systemStatus(MavState.MAV_STATE_ACTIVE)
                    .build());
            sendDatagram(sitlSocket, gatewayPort, heartbeatFrame);

            Thread.sleep(100);

            byte[] positionFrame = encodeMavlinkV2(1, 1, GlobalPositionInt.builder()
                    .timeBootMs(1000L)
                    .lat(107_769_000)
                    .lon(1_067_009_000)
                    .alt(85_500)
                    .relativeAlt(65_000)
                    .vx(1000)
                    .vy(0)
                    .vz(-50)
                    .hdg(9000)
                    .build());
            sendDatagram(sitlSocket, gatewayPort, positionFrame);

            ArgumentCaptor<TelemetryRecord> savedCaptor = ArgumentCaptor.forClass(TelemetryRecord.class);
            verify(telemetryRepo, timeout(3000).atLeastOnce()).save(savedCaptor.capture());

            TelemetryRecord persisted = savedCaptor.getValue();
            assertThat(persisted.getDroneId()).isEqualTo("drn-px4-loopback");
            assertThat(persisted.getFlightId()).isEqualTo("flt-px4-loopback");
            assertThat(persisted.getLatitude()).isCloseTo(10.7769, within(1e-4));
            assertThat(persisted.getLongitude()).isCloseTo(106.7009, within(1e-4));
            assertThat(persisted.getAltitude()).isCloseTo(85.5, within(0.1));
            assertThat(persisted.getAltitudeAgl()).isCloseTo(65.0, within(0.1));
            assertThat(persisted.getSource()).isEqualTo("mavlink");

            verify(kafkaTemplate, timeout(3000).atLeastOnce())
                    .send(eq("utm.telemetry.ingest"), eq("drn-px4-loopback"), any());
            verify(messagingTemplate, timeout(3000).atLeastOnce())
                    .send(eq("/topic/telemetry/live"), any(Message.class));
            assertThat(latestStore.getLatestByDroneId("drn-px4-loopback")).isPresent();
            assertThat(latestStore.getLatestByFlightId("flt-px4-loopback")).isPresent();
        } finally {
            mavlinkAdapter.shutdown();
            gateway.shutdown();
            eventPublisher.shutdown();
        }
    }

    @Test
    @DisplayName("TelemetryIngestPortImpl handles null/invalid commands gracefully without propagating HTTP errors")
    void telemetryIngestPort_invalidOrNullCommand_returnsFalseSafely() {
        TelemetryRecordRepository telemetryRepo = mock(TelemetryRecordRepository.class);
        TelemetryEventPublisher eventPublisher = new TelemetryEventPublisher(null, null, "utm.telemetry.ingest");
        TelemetryServiceImpl telemetryService = new TelemetryServiceImpl(
                telemetryRepo, Mappers.getMapper(TelemetryMapper.class),
                new AstmTelemetryNormalizationPolicy(), new RedisTelemetryLatestStore(null, null), eventPublisher);
        TelemetryIngestPortImpl port = new TelemetryIngestPortImpl(telemetryService);

        try {
            assertThat(port.ingestFromGateway(null)).isFalse();
            assertThat(port.ingestFromGateway(new TelemetryIngestCommand(
                    "   ", null, 10.77, 106.70, 50.0, 5.0, 90.0, 0.0, 0.0, 90.0, 80.0,
                    ZonedDateTime.now(ZoneOffset.UTC)))).isFalse();
            assertThat(port.ingestBatchFromGateway(List.of())).isZero();
        } finally {
            eventPublisher.shutdown();
        }
    }

    @Test
    @DisplayName("DeviceWebSocketConfig prioritizes /ws/devices handler mapping order=0 ahead of STOMP SockJS mapping")
    void deviceWebSocketConfig_setsHandlerMappingOrderZero() {
        WebSocketProtocolAdapter adapter = mock(WebSocketProtocolAdapter.class);
        DeviceHandshakeInterceptor interceptor = mock(DeviceHandshakeInterceptor.class);
        ServletWebSocketHandlerRegistry registry = mock(ServletWebSocketHandlerRegistry.class);
        WebSocketHandlerRegistration registration = mock(WebSocketHandlerRegistration.class);

        when(registry.addHandler(adapter, "/ws/devices")).thenReturn(registration);
        when(registration.addInterceptors(interceptor)).thenReturn(registration);
        when(registration.setAllowedOriginPatterns("*")).thenReturn(registration);

        DeviceWebSocketConfig config = new DeviceWebSocketConfig(adapter, interceptor);
        config.registerWebSocketHandlers(registry);

        verify(registry).setOrder(0);
        verify(registry).addHandler(adapter, "/ws/devices");
        verify(registration).addInterceptors(interceptor);
    }

    private static byte[] encodeMavlinkV2(int sysId, int compId, Object payload) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        MavlinkConnection conn = MavlinkConnection.create(InputStream.nullInputStream(), out);
        conn.send2(sysId, compId, payload);
        return out.toByteArray();
    }

    private static void sendDatagram(DatagramSocket socket, int targetPort, byte[] data) throws Exception {
        DatagramPacket packet = new DatagramPacket(data, data.length, InetAddress.getLoopbackAddress(), targetPort);
        socket.send(packet);
    }
}
