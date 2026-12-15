package com.utm.telemetrygw.connectivity.protocol;

import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.application.ProtocolGatewayService;
import com.utm.telemetrygw.connectivity.application.TelemetryForwardingCoordinator;
import com.utm.telemetrygw.connectivity.application.port.ProtocolAdapter;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityFlightProjectionHandler;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProperties;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestPort;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent.WaypointSummary;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: ProtocolGatewayService (Waypoint Extraction)")
class ProtocolGatewayServiceTest {

    @Test
    @DisplayName("extractWaypoints - prefers plannedRoute over ground waypoints and strips redundant departure 0m anchor")
    void extractWaypoints_prefersPlannedRouteAndStripsGroundDepartureAnchor() {
        List<List<Double>> plannedRoute = List.of(
                List.of(106.7009, 10.7769, 0.0),
                List.of(106.7009, 10.7769, 20.0),
                List.of(106.7021, 10.7772, 60.0),
                List.of(106.7338, 10.7847, 60.0),
                List.of(106.7350, 10.7850, 20.0),
                List.of(106.7350, 10.7850, 0.0)
        );
        List<WaypointSummary> groundHubWaypoints = List.of(
                new WaypointSummary(1, "Departure: Saigon Central Vertiport", 10.7769, 106.7009, 12.5),
                new WaypointSummary(2, "Arrival: Thu Thiem Waterfront Vertiport", 10.7850, 106.7350, 8.0)
        );
        FlightLifecycleContractEvent flight = new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_STARTED,
                "flt-1", "FLT-20261205-TEST", null, null, null, null,
                "drn-1", "hub-a", "hub-b", "hub-b", "ACTIVE",
                null, null, null, Instant.now(), null, null, null,
                60.0, plannedRoute, groundHubWaypoints
        );

        List<double[]> extracted = ProtocolGatewayService.extractWaypoints(flight);

        assertThat(extracted).hasSize(5);
        assertThat(extracted.get(0)[0]).isCloseTo(10.7769, within(1e-6));
        assertThat(extracted.get(0)[1]).isCloseTo(106.7009, within(1e-6));
        assertThat(extracted.get(0)[2]).isCloseTo(20.0, within(1e-6));
        assertThat(extracted.get(1)[2]).isCloseTo(60.0, within(1e-6));
        assertThat(extracted.get(2)[2]).isCloseTo(60.0, within(1e-6));
        assertThat(extracted.get(3)[2]).isCloseTo(20.0, within(1e-6));
        assertThat(extracted.get(4)[0]).isCloseTo(10.7850, within(1e-6));
        assertThat(extracted.get(4)[1]).isCloseTo(106.7350, within(1e-6));
        assertThat(extracted.get(4)[2]).isCloseTo(0.0, within(1e-6));
    }

    @Test
    @DisplayName("extractWaypoints - falls back to waypoints using cruisingAltitudeM when plannedRoute has fewer than 2 points")
    void extractWaypoints_whenPlannedRouteMissing_fallsBackToWaypointsWithSafeDefaultAlt() {
        List<WaypointSummary> wps = List.of(
                new WaypointSummary(1, "WP1", 10.7769, 106.7009, 0.0),
                new WaypointSummary(2, "WP2", 10.7850, 106.7350, 45.0)
        );
        FlightLifecycleContractEvent flight = new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_STARTED,
                "flt-2", "FLT-2", null, null, null, null,
                "drn-2", "hub-a", "hub-b", "hub-b", "ACTIVE",
                null, null, null, Instant.now(), null, null, null,
                60.0, null, wps
        );

        List<double[]> extracted = ProtocolGatewayService.extractWaypoints(flight);

        assertThat(extracted).hasSize(2);
        assertThat(extracted.get(0)[2]).isCloseTo(60.0, within(1e-6));
        assertThat(extracted.get(1)[2]).isCloseTo(45.0, within(1e-6));
    }

    @Test
    @DisplayName("onFlightLifecycleEvent clears cached flight mission on connected adapter when flight terminates")
    @SuppressWarnings("unchecked")
    void onFlightLifecycleEvent_flightCompleted_clearsAdapterMissionState() {
        ProtocolAdapter adapter = mock(ProtocolAdapter.class);
        when(adapter.getProtocolName()).thenReturn("mavlink");
        when(adapter.isEnabled()).thenReturn(true);
        when(adapter.isDeviceConnected("dev-1")).thenReturn(true);

        DeviceRegistrationRepository regRepo = mock(DeviceRegistrationRepository.class);
        DeviceRegistration reg = DeviceRegistration.builder()
                .id("dev-1")
                .droneId("drn-1")
                .deviceIdentifier("PX4-1")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .build();
        when(regRepo.findByDroneIdAndRegistrationStatusNot("drn-1", DeviceRegistrationStatus.REVOKED))
                .thenReturn(Optional.of(reg));

        ConnectivityFlightProjectionHandler projectionHandler = mock(ConnectivityFlightProjectionHandler.class);
        MavlinkProperties props = new MavlinkProperties();
        TelemetryForwardingCoordinator coordinator = new TelemetryForwardingCoordinator(
                regRepo,
                mock(TelemetryIngestPort.class),
                projectionHandler,
                new MessageNormalizerService(new TelemetryProtocolNormalizer()),
                props,
                new AdaptiveRatePolicy(),
                null,
                null);
        ProtocolGatewayService gateway = new ProtocolGatewayService(
                List.of(adapter),
                regRepo,
                projectionHandler,
                props,
                Mockito.mock(ObjectProvider.class),
                coordinator);

        gateway.onFlightLifecycleEvent(new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_COMPLETED,
                "flt-1", "FLT-1", null, null, null, null,
                "drn-1", "hub-a", "hub-b", "hub-b", "COMPLETED",
                null, 0.2, null, Instant.now(), null, null, null));

        verify(adapter).clearFlightMission("dev-1");
        gateway.shutdown();
    }

    @Test
    @DisplayName("resolveForwardIntervalMs enforces ASTM F3411-22a <= 1000ms for active airborne NORMAL/ENHANCED and 100ms for EMERGENCY")
    @SuppressWarnings("unchecked")
    void resolveForwardIntervalMs_enforcesAstm1HzAirborneCeilingAndEmergency10Hz() {
        MavlinkProperties props = new MavlinkProperties();
        props.setTelemetryMinIntervalMs(2_000L);
        DeviceRegistrationRepository regRepo = mock(DeviceRegistrationRepository.class);
        ConnectivityFlightProjectionHandler projectionHandler = mock(ConnectivityFlightProjectionHandler.class);
        TelemetryForwardingCoordinator coordinator = new TelemetryForwardingCoordinator(
                regRepo,
                mock(TelemetryIngestPort.class),
                projectionHandler,
                new MessageNormalizerService(new TelemetryProtocolNormalizer()),
                props,
                new AdaptiveRatePolicy(),
                null,
                null);
        ProtocolGatewayService gateway = new ProtocolGatewayService(
                List.of(),
                regRepo,
                projectionHandler,
                props,
                Mockito.mock(ObjectProvider.class),
                coordinator);
        try {
            assertThat(gateway.resolveForwardIntervalMs(TelemetryMode.NORMAL)).isEqualTo(1_000L);
            assertThat(gateway.resolveForwardIntervalMs(TelemetryMode.ENHANCED)).isEqualTo(1_000L);
            assertThat(gateway.resolveForwardIntervalMs(TelemetryMode.EMERGENCY)).isEqualTo(100L);
            assertThat(gateway.resolveForwardIntervalMs(TelemetryMode.IDLE)).isEqualTo(30_000L);
        } finally {
            gateway.shutdown();
        }
    }

    @Test
    @DisplayName("touchDevicePresence emits device connected once on OFFLINE->ONLINE and does not re-emit when already ONLINE")
    @SuppressWarnings("unchecked")
    void touchDevicePresence_offlineDevice_emitsConnectedOnceAndSkipsWhenAlreadyOnline() {
        DeviceRegistrationRepository regRepo = mock(DeviceRegistrationRepository.class);
        ConnectivityDeviceEventPublisher eventPublisher = mock(ConnectivityDeviceEventPublisher.class);
        DeviceRegistration reg = DeviceRegistration.builder()
                .id("dev-gw-1")
                .droneId("drn-gw-1")
                .deviceIdentifier("PX4-GW-1")
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .connectionStatus(DeviceConnectionStatus.OFFLINE)
                .telemetryMode(TelemetryMode.NORMAL)
                .build();
        when(regRepo.findById("dev-gw-1")).thenReturn(Optional.of(reg));
        when(regRepo.save(any(DeviceRegistration.class))).thenAnswer(inv -> inv.getArgument(0));

        ConnectivityFlightProjectionHandler projectionHandler = mock(ConnectivityFlightProjectionHandler.class);
        MavlinkProperties props = new MavlinkProperties();
        TelemetryForwardingCoordinator coordinator = new TelemetryForwardingCoordinator(
                regRepo,
                mock(TelemetryIngestPort.class),
                projectionHandler,
                new MessageNormalizerService(new TelemetryProtocolNormalizer()),
                props,
                new AdaptiveRatePolicy(),
                eventPublisher,
                null);
        ProtocolGatewayService gateway = new ProtocolGatewayService(
                List.of(),
                regRepo,
                projectionHandler,
                props,
                Mockito.mock(ObjectProvider.class),
                coordinator);
        try {
            assertThat(gateway.touchDevicePresence("dev-gw-1")).isTrue();
            assertThat(reg.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
            verify(eventPublisher, times(1)).publishDeviceConnected(reg);
            verify(eventPublisher, never()).publishDeviceDisconnected(any());

            assertThat(gateway.touchDevicePresence("dev-gw-1")).isTrue();
            verify(eventPublisher, times(1)).publishDeviceConnected(reg);
            verify(regRepo, times(1)).touchPresence(
                    Mockito.eq("dev-gw-1"), Mockito.eq(DeviceConnectionStatus.ONLINE), any(ZonedDateTime.class));
        } finally {
            gateway.shutdown();
        }
    }
}
