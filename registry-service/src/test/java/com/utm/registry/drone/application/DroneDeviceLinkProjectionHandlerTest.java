package com.utm.registry.drone.application;

import com.utm.contracts.event.DeviceLinkContractEvent;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneDeviceLinkProjection;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneDeviceLinkProjectionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: DroneDeviceLinkProjectionHandler")
class DroneDeviceLinkProjectionHandlerTest {

    @Mock
    private DroneDeviceLinkProjectionRepository projectionRepository;

    @InjectMocks
    private DroneDeviceLinkProjectionHandler handler;

    @Test
    @DisplayName("Should upsert device link projection in UPPER_SNAKE_CASE on DEVICE_CONNECTED")
    void handle_deviceConnected_upsertsOnlineProjection() {
        Instant now = Instant.parse("2026-12-13T12:00:00Z");
        DeviceLinkContractEvent event = new DeviceLinkContractEvent(
                DeviceLinkContractEvent.DEVICE_CONNECTED,
                "dev-1", "drone-1", "MAC-001", "mavlink", "online", "active", now, now);
        when(projectionRepository.findById("drone-1")).thenReturn(Optional.empty());

        handler.handle(event);

        ArgumentCaptor<DroneDeviceLinkProjection> captor = ArgumentCaptor.forClass(DroneDeviceLinkProjection.class);
        verify(projectionRepository).save(captor.capture());
        DroneDeviceLinkProjection saved = captor.getValue();
        assertThat(saved.getDroneId()).isEqualTo("drone-1");
        assertThat(saved.getDeviceId()).isEqualTo("dev-1");
        assertThat(saved.getDeviceIdentifier()).isEqualTo("MAC-001");
        assertThat(saved.getProtocol()).isEqualTo("MAVLINK");
        assertThat(saved.getConnectionStatus()).isEqualTo("ONLINE");
        assertThat(saved.getRegistrationStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("Should mark projection REVOKED and OFFLINE on DEVICE_REVOKED")
    void handle_deviceRevoked_marksRevokedAndOffline() {
        Instant initial = Instant.parse("2026-12-13T12:00:00Z");
        Instant revokeTime = Instant.parse("2026-12-13T12:05:00Z");
        DroneDeviceLinkProjection existing = DroneDeviceLinkProjection.builder()
                .droneId("drone-1")
                .deviceId("dev-1")
                .connectionStatus("ONLINE")
                .registrationStatus("ACTIVE")
                .lastEventAt(initial.atZone(ZoneOffset.UTC))
                .build();
        when(projectionRepository.findById("drone-1")).thenReturn(Optional.of(existing));

        DeviceLinkContractEvent revoked = new DeviceLinkContractEvent(
                DeviceLinkContractEvent.DEVICE_REVOKED,
                "dev-1", "drone-1", "MAC-001", "mavlink", "offline", "revoked", initial, revokeTime);

        handler.handle(revoked);

        verify(projectionRepository).save(existing);
        assertThat(existing.getConnectionStatus()).isEqualTo("OFFLINE");
        assertThat(existing.getRegistrationStatus()).isEqualTo("REVOKED");
    }

    @Test
    @DisplayName("Should ignore stale device link events older than lastEventAt")
    void handle_staleEvent_ignoresUpdate() {
        Instant newer = Instant.parse("2026-12-13T12:10:00Z");
        Instant older = Instant.parse("2026-12-13T12:02:00Z");
        DroneDeviceLinkProjection existing = DroneDeviceLinkProjection.builder()
                .droneId("drone-1")
                .deviceId("dev-1")
                .connectionStatus("OFFLINE")
                .registrationStatus("REVOKED")
                .lastEventAt(newer.atZone(ZoneOffset.UTC))
                .build();
        when(projectionRepository.findById("drone-1")).thenReturn(Optional.of(existing));

        DeviceLinkContractEvent staleConnected = new DeviceLinkContractEvent(
                DeviceLinkContractEvent.DEVICE_CONNECTED,
                "dev-1", "drone-1", "MAC-001", "mavlink", "online", "active", older, older);

        handler.handle(staleConnected);

        verify(projectionRepository, never()).save(any());
        assertThat(existing.getRegistrationStatus()).isEqualTo("REVOKED");
    }
}
