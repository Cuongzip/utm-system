package com.utm.telemetrygw.connectivity.service;

import com.utm.commonlibrary.kafka.event.EmergencyStateEvent;
import com.utm.telemetrygw.connectivity.api.viewmodel.telemetry.DeviceTelemetryModeVm;
import com.utm.telemetrygw.connectivity.application.AdaptiveRateServiceImpl;
import com.utm.telemetrygw.connectivity.application.DeviceRegistrationService;
import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.application.ProtocolGatewayService;
import com.utm.telemetrygw.connectivity.application.TelemetryForwardingCoordinator;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceType;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityFlightProjectionHandler;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityKafkaConsumer;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProperties;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestPort;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.MessageHeaders;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: AdaptiveRateServiceImpl (Lease Arbiter, Hysteresis & ASTM F3411-22a)")
class AdaptiveRateServiceImplTest {

    @Mock
    private DeviceRegistrationService deviceRegistrationService;

    @Mock
    private DeviceRegistrationRepository deviceRegistrationRepository;

    @Mock
    private ProtocolGatewayService protocolGatewayService;

    private MutableClock clock;
    private AdaptiveRateServiceImpl adaptiveRateService;
    private DeviceRegistration device;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-07T10:00:00Z"));
        adaptiveRateService = new AdaptiveRateServiceImpl(
                deviceRegistrationService,
                deviceRegistrationRepository,
                protocolGatewayService,
                new AdaptiveRatePolicy(),
                10_000L,
                clock
        );
        device = DeviceRegistration.builder()
                .id("dev-lease-1")
                .deviceType(DeviceType.DRONE)
                .droneId("drone-lease-1")
                .deviceIdentifier("PX4-1")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .connectionStatus(DeviceConnectionStatus.ONLINE)
                .telemetryMode(TelemetryMode.IDLE)
                .supportedProtocols(List.of("mavlink"))
                .build();
        lenient().when(deviceRegistrationRepository.findByDroneIdAndRegistrationStatusNot(
                        "drone-lease-1", DeviceRegistrationStatus.REVOKED))
                .thenReturn(Optional.of(device));
    }

    @Test
    @DisplayName("Multi-incident lease arbitration keeps EMERGENCY until all incidents resolve and enforces 10s downgrade dwell")
    void multiIncidentLeases_holdEmergencyUntilAllClearedAndEnforceDwell() {
        adaptiveRateService.onFlightStarted("drone-lease-1", "flt-1", "Flight started");
        verify(deviceRegistrationRepository).updateTelemetryMode("dev-lease-1", TelemetryMode.NORMAL, "Flight started");
        verify(protocolGatewayService).pushTelemetryRate("dev-lease-1", TelemetryMode.NORMAL, 1.0, 1000L);
        clearInvocations(deviceRegistrationRepository, protocolGatewayService);

        adaptiveRateService.onEmergencyCreated("drone-lease-1", "inc-1", "Battery low");
        verify(deviceRegistrationRepository).updateTelemetryMode("dev-lease-1", TelemetryMode.EMERGENCY, "Battery low");
        verify(protocolGatewayService).pushTelemetryRate("dev-lease-1", TelemetryMode.EMERGENCY, 10.0, 100L);
        clearInvocations(deviceRegistrationRepository, protocolGatewayService);

        adaptiveRateService.onEmergencyCreated("drone-lease-1", "inc-2", "Geofence breach");
        verify(deviceRegistrationRepository, never()).updateTelemetryMode(anyString(), any(), anyString());
        verify(protocolGatewayService, never()).pushTelemetryRate(anyString(), any(), anyDouble(), anyLong());

        adaptiveRateService.onEmergencyResolved("drone-lease-1", "inc-1", "Battery recovered");
        clock.advanceSeconds(15);
        adaptiveRateService.processPendingDowngrades();
        verify(deviceRegistrationRepository, never()).updateTelemetryMode(anyString(), any(), anyString());
        verify(protocolGatewayService, never()).pushTelemetryRate(anyString(), any(), anyDouble(), anyLong());

        adaptiveRateService.onEmergencyResolved("drone-lease-1", "inc-2", "Geofence cleared");
        clock.advanceSeconds(5);
        adaptiveRateService.processPendingDowngrades();
        verify(deviceRegistrationRepository, never()).updateTelemetryMode(anyString(), any(), anyString());

        clock.advanceSeconds(5);
        adaptiveRateService.processPendingDowngrades();
        verify(deviceRegistrationRepository, times(1))
                .updateTelemetryMode("dev-lease-1", TelemetryMode.NORMAL, "Geofence cleared");
        verify(protocolGatewayService, times(1))
                .pushTelemetryRate("dev-lease-1", TelemetryMode.NORMAL, 1.0, 1000L);
    }

    @Test
    @DisplayName("Post-landing incident resolution never bumps grounded IDLE drone up to NORMAL")
    void postLandingIncidentResolved_doesNotBumpIdleToNormal() {
        ConnectivityKafkaConsumer.EmergencyEventsConsumer emergencyConsumer =
                new ConnectivityKafkaConsumer.EmergencyEventsConsumer(adaptiveRateService);
        MessageHeaders headers = new MessageHeaders(Map.of());

        emergencyConsumer.onEmergencyEvent(
                "drone-lease-1",
                new EmergencyStateEvent(
                        EmergencyStateEvent.INCIDENT_RESOLVED,
                        "inc-stale",
                        "INC-STALE",
                        "drone-lease-1",
                        "flt-old",
                        "BATTERY_LOW",
                        "WARNING",
                        "RESOLVED",
                        "RTH",
                        "Resolved after landing",
                        ZonedDateTime.now(ZoneOffset.UTC)
                ),
                headers
        );

        verify(deviceRegistrationRepository, never()).updateTelemetryMode(anyString(), any(), anyString());
        verify(protocolGatewayService, never()).pushTelemetryRate(anyString(), any(), anyDouble(), anyLong());
    }

    @Test
    @DisplayName("Flight completion followed by incident resolution steps down directly to IDLE without bouncing to NORMAL")
    void flightEndedBeforeIncidentResolved_downgradesToIdleAfterDwell() {
        ConnectivityKafkaConsumer.FlightEventsConsumer flightConsumer =
                new ConnectivityKafkaConsumer.FlightEventsConsumer(adaptiveRateService, null, null);
        ConnectivityKafkaConsumer.EmergencyEventsConsumer emergencyConsumer =
                new ConnectivityKafkaConsumer.EmergencyEventsConsumer(adaptiveRateService);
        MessageHeaders headers = new MessageHeaders(Map.of());

        flightConsumer.onFlightEvent(
                "drone-lease-1",
                new FlightLifecycleContractEvent(
                        FlightLifecycleContractEvent.FLIGHT_STARTED,
                        "flt-1", "FLT-1", null, null, null, null,
                        "drone-lease-1", "hub-a", "hub-b", null, "IN_PROGRESS",
                        null, null, null, Instant.now(), null, null, null),
                headers
        );
        emergencyConsumer.onEmergencyEvent(
                "drone-lease-1",
                new EmergencyStateEvent(
                        EmergencyStateEvent.INCIDENT_CREATED,
                        "inc-9", "INC-9", "drone-lease-1", "flt-1",
                        "MOTOR_FAILURE", "CRITICAL", "ACTIVE", "LAND", "Motor fault", ZonedDateTime.now(ZoneOffset.UTC)),
                headers
        );
        clearInvocations(deviceRegistrationRepository, protocolGatewayService);

        flightConsumer.onFlightEvent(
                "drone-lease-1",
                new FlightLifecycleContractEvent(
                        FlightLifecycleContractEvent.FLIGHT_COMPLETED,
                        "flt-1", "FLT-1", null, null, null, null,
                        "drone-lease-1", "hub-a", "hub-b", "hub-b", "COMPLETED",
                        null, 0.1, null, Instant.now(), null, null, null),
                headers
        );
        clock.advanceSeconds(15);
        adaptiveRateService.processPendingDowngrades();
        verify(deviceRegistrationRepository, never()).updateTelemetryMode(anyString(), any(), anyString());

        emergencyConsumer.onEmergencyEvent(
                "drone-lease-1",
                new EmergencyStateEvent(
                        EmergencyStateEvent.INCIDENT_RESOLVED,
                        "inc-9", "INC-9", "drone-lease-1", "flt-1",
                        "MOTOR_FAILURE", "CRITICAL", "RESOLVED", "LAND", "Cleared", ZonedDateTime.now(ZoneOffset.UTC)),
                headers
        );
        clock.advanceSeconds(10);
        adaptiveRateService.processPendingDowngrades();

        verify(deviceRegistrationRepository).updateTelemetryMode(
                eq("dev-lease-1"), eq(TelemetryMode.IDLE), anyString());
        verify(protocolGatewayService).pushTelemetryRate(
                "dev-lease-1", TelemetryMode.IDLE, TelemetryMode.IDLE.getRateHz(), 30_000L);
    }

    @Test
    @DisplayName("ASTM F3411-22a: airborne NORMAL interval stays <= 1000ms and active emergency cannot be manually downgraded")
    @SuppressWarnings("unchecked")
    void astmF3411Compliance_normalRateAtLeast1HzAndEmergencyTakesPrecedence() {
        assertThat(TelemetryMode.NORMAL.getRateHz()).isGreaterThanOrEqualTo(1.0);
        assertThat(TelemetryMode.NORMAL.getIntervalMs()).isLessThanOrEqualTo(1_000);

        MavlinkProperties props = new MavlinkProperties();
        props.setTelemetryMinIntervalMs(2_000L);
        ConnectivityFlightProjectionHandler projectionHandler = mock(ConnectivityFlightProjectionHandler.class);
        TelemetryForwardingCoordinator coordinator = new TelemetryForwardingCoordinator(
                deviceRegistrationRepository,
                mock(TelemetryIngestPort.class),
                projectionHandler,
                new MessageNormalizerService(new TelemetryProtocolNormalizer()),
                props,
                new AdaptiveRatePolicy(),
                null,
                null);
        ProtocolGatewayService gateway = new ProtocolGatewayService(
                List.of(),
                deviceRegistrationRepository,
                projectionHandler,
                props,
                Mockito.mock(ObjectProvider.class),
                coordinator);
        try {
            assertThat(AdaptiveRateServiceImpl.configFor(TelemetryMode.NORMAL).intervalMs()).isEqualTo(1_000);
            assertThat(gateway.getTelemetryCountForProtocol("mavlink")).isZero();
        } finally {
            gateway.shutdown();
        }

        adaptiveRateService.onFlightStarted("drone-lease-1", "flt-astm", "Flight started");
        adaptiveRateService.onEmergencyCreated("drone-lease-1", "inc-astm", "Active emergency");
        device.setTelemetryMode(TelemetryMode.EMERGENCY);
        when(deviceRegistrationService.requireEntityByKey("dev-lease-1")).thenReturn(device);
        clearInvocations(deviceRegistrationRepository, protocolGatewayService);

        DeviceTelemetryModeVm result = adaptiveRateService.setDeviceTelemetryMode(
                "dev-lease-1", TelemetryMode.IDLE, "Manual attempt during emergency");

        assertThat(result.telemetryMode()).isEqualTo(TelemetryMode.EMERGENCY);
        verify(deviceRegistrationRepository, never()).save(any());
        verify(protocolGatewayService, never()).pushTelemetryRate(anyString(), any(), anyDouble(), anyLong());
    }

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(t -> t.plusSeconds(seconds));
        }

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
            return current.get();
        }
    }
}
