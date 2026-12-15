package com.utm.telemetrygw.connectivity.service;

import com.utm.commonlibrary.kafka.event.DroneCommandAckEvent;
import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.CommandStatsVm;
import com.utm.telemetrygw.connectivity.application.AdaptiveRateService;
import com.utm.telemetrygw.connectivity.application.CommandRouterServiceImpl;
import com.utm.telemetrygw.connectivity.application.ConnectivityStatsQueryService;
import com.utm.telemetrygw.connectivity.application.ProtocolGatewayService;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceType;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;
import com.utm.telemetrygw.connectivity.domain.model.OutboundDroneCommand;
import com.utm.telemetrygw.connectivity.domain.policy.CommandPriorityPolicy;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.CommandAckPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: CommandRouterServiceImpl Retry, Timeout & Real ACK Correlation")
class CommandRouterRetryAndAckTest {

    @Mock
    private DeviceRegistrationRepository deviceRegistrationRepository;

    @Mock
    private AdaptiveRateService adaptiveRateService;

    @Mock
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Mock
    private ProtocolGatewayService protocolGatewayService;

    private CommandRouterServiceImpl router;
    private DeviceRegistration device;

    @BeforeEach
    void setUp() {
        ConnectivityStatsQueryService statsQueryService = new ConnectivityStatsQueryService(
                deviceRegistrationRepository, adaptiveRateService, protocolGatewayService);
        CommandAckPublisher ackPublisher = new CommandAckPublisher(kafkaTemplate, "utm.drone.command.acks");
        router = new CommandRouterServiceImpl(
                deviceRegistrationRepository,
                statsQueryService,
                new CommandPriorityPolicy(),
                ackPublisher,
                protocolGatewayService);
        router.setRetryTimeoutOverrideMs(250L);

        device = DeviceRegistration.builder()
                .id("dev-px4-1")
                .deviceType(DeviceType.DRONE)
                .droneId("drn-px4-1")
                .deviceIdentifier("PX4-1")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .connectionStatus(DeviceConnectionStatus.ONLINE)
                .supportedProtocols(List.of("mavlink"))
                .build();
    }

    @AfterEach
    void tearDown() {
        router.shutdownScheduler();
    }

    @Test
    @DisplayName("Should cancel retry timer and emit COMPLETED ACK when adapter confirms command")
    void routeCommand_realAckArrives_cancelsPendingAndPublishesCompleted() throws InterruptedException {
        when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                "drn-px4-1", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(device));
        when(protocolGatewayService.isDeviceConnected("dev-px4-1")).thenReturn(true);
        when(protocolGatewayService.sendCommand(eq("dev-px4-1"), any(OutboundDroneCommand.class)))
                .thenReturn(Optional.of("mavlink"));

        router.routeCommand(new DroneCommandEvent(
                "cmd-tkof", "drn-px4-1", "flt-1", "takeoff", 2, "{\"altitude\":25}", "PENDING", ZonedDateTime.now()));
        assertThat(router.getCommandStats().pendingCount()).isEqualTo(1L);

        router.handleAdapterAck(new NormalizedCommandAck(
                "cmd-tkof", "drn-px4-1", "dev-px4-1", "mavlink", "COMPLETED", "PX4 TAKEOFF -> MAV_RESULT_ACCEPTED", 0));

        Thread.sleep(320L);

        CommandStatsVm stats = router.getCommandStats();
        assertThat(stats.pendingCount()).isZero();
        assertThat(stats.totalRouted()).isEqualTo(1L);
        assertThat(stats.totalAcknowledged()).isEqualTo(1L);
        assertThat(stats.totalFailed()).isZero();
        verify(protocolGatewayService, times(1)).sendCommand(eq("dev-px4-1"), any());

        ArgumentCaptor<DroneCommandAckEvent> ackCaptor = ArgumentCaptor.forClass(DroneCommandAckEvent.class);
        verify(kafkaTemplate, times(2)).send(eq("utm.drone.command.acks"), eq("drn-px4-1"), ackCaptor.capture());
        assertThat(ackCaptor.getAllValues().get(0).status()).isEqualTo("SENT");
        assertThat(ackCaptor.getAllValues().get(1).status()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("Should retry up to maxRetries on timeout and emit FAILED ACK when hardware never responds")
    void routeCommand_noAckTimeout_retriesAndPublishesFailed() throws InterruptedException {
        when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                "drn-px4-1", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(device));
        when(protocolGatewayService.isDeviceConnected("dev-px4-1")).thenReturn(true);
        when(protocolGatewayService.sendCommand(eq("dev-px4-1"), any(OutboundDroneCommand.class)))
                .thenReturn(Optional.of("mavlink"));

        router.routeCommand(new DroneCommandEvent(
                "cmd-rtl", "drn-px4-1", "flt-1", "rtl", 1, null, "PENDING", ZonedDateTime.now()));

        long deadline = System.currentTimeMillis() + 3000L;
        while (router.getCommandStats().totalFailed() == 0L && System.currentTimeMillis() < deadline) {
            Thread.sleep(20L);
        }

        CommandStatsVm stats = router.getCommandStats();
        assertThat(stats.pendingCount()).isZero();
        assertThat(stats.totalFailed()).isEqualTo(1L);
        verify(protocolGatewayService, times(3)).sendCommand(eq("dev-px4-1"), any());

        ArgumentCaptor<DroneCommandAckEvent> ackCaptor = ArgumentCaptor.forClass(DroneCommandAckEvent.class);
        verify(kafkaTemplate, atLeast(2)).send(eq("utm.drone.command.acks"), eq("drn-px4-1"), ackCaptor.capture());
        DroneCommandAckEvent finalAck = ackCaptor.getAllValues().getLast();
        assertThat(finalAck.status()).isEqualTo("FAILED");
        assertThat(finalAck.retryCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Should fall back to simulation when no live protocol session exists")
    void routeCommand_noLiveAdapter_routesToSimulationFallback() {
        when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                "drn-px4-1", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(device));
        when(protocolGatewayService.isDeviceConnected("dev-px4-1")).thenReturn(false);

        router.routeCommand(new DroneCommandEvent(
                "cmd-sim", "drn-px4-1", "flt-1", "takeoff", 2, null, "PENDING", ZonedDateTime.now()));

        CommandStatsVm stats = router.getCommandStats();
        assertThat(stats.totalSimulated()).isEqualTo(1L);
        assertThat(stats.totalRouted()).isZero();
        assertThat(stats.totalAcknowledged()).isZero();
    }

    @Test
    @DisplayName("Should apply 5s minimum timeout for MAVLink mission-upload commands such as RTL instead of retrying at 1s")
    void routeCommand_rtlOverMavlink_usesMissionUploadMinimumTimeout() throws InterruptedException {
        router.setRetryTimeoutOverrideMs(null);
        when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                "drn-px4-1", DeviceRegistrationStatus.REVOKED)).thenReturn(Optional.of(device));
        when(protocolGatewayService.isDeviceConnected("dev-px4-1")).thenReturn(true);
        when(protocolGatewayService.sendCommand(eq("dev-px4-1"), any(OutboundDroneCommand.class)))
                .thenReturn(Optional.of("mavlink"));

        router.routeCommand(new DroneCommandEvent(
                "cmd-rtl-5s", "drn-px4-1", "flt-1", "rtl", 1, null, "PENDING", ZonedDateTime.now()));
        Thread.sleep(1200L);

        verify(protocolGatewayService, times(1)).sendCommand(eq("dev-px4-1"), any());

        router.handleAdapterAck(new NormalizedCommandAck(
                "cmd-rtl-5s", "drn-px4-1", "dev-px4-1", "mavlink", "COMPLETED", "Mission upload MAV_MISSION_ACCEPTED", 0));

        CommandStatsVm stats = router.getCommandStats();
        assertThat(stats.pendingCount()).isZero();
        assertThat(stats.totalAcknowledged()).isEqualTo(1L);
        assertThat(stats.totalFailed()).isZero();
    }
}
