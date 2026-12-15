package com.utm.telemetrygw.connectivity.service;

import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceHeartbeatPostVm;
import com.utm.telemetrygw.connectivity.application.DeviceRegistrationServiceImpl;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: DeviceRegistrationServiceImpl Sweeper & Lookup")
class DeviceConnectivitySweeperTest {

    @Mock
    private DeviceRegistrationRepository repository;

    private DeviceRegistrationServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new DeviceRegistrationServiceImpl(repository, null, null, null, null, null, null, null);
    }

    @Test
    @DisplayName("sweepExpiredDevices marks devices unseen for >30s as OFFLINE while keeping fresh ones ONLINE")
    void sweepExpiredDevices_marksStaleDevicesOffline() {
        DeviceRegistration stale = DeviceRegistration.builder()
                .id("dev-1")
                .deviceIdentifier("DEV-STALE-01")
                .connectionStatus(DeviceConnectionStatus.ONLINE)
                .lastSeenAt(ZonedDateTime.now().minusSeconds(45))
                .build();
        DeviceRegistration fresh = DeviceRegistration.builder()
                .id("dev-2")
                .deviceIdentifier("DEV-FRESH-02")
                .connectionStatus(DeviceConnectionStatus.ONLINE)
                .lastSeenAt(ZonedDateTime.now().minusSeconds(5))
                .build();

        when(repository.findExpiredByConnectionStatus(eq(DeviceConnectionStatus.ONLINE), any(ZonedDateTime.class)))
                .thenReturn(List.of(stale));

        service.sweepExpiredDevices();

        assertThat(stale.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.OFFLINE);
        assertThat(fresh.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
        verify(repository).saveAll(List.of(stale));
        verify(repository, never()).findByConnectionStatus(any());
    }

    @Test
    @DisplayName("processHeartbeat resolves lowercase device identifiers case-insensitively")
    void processHeartbeat_lowercaseIdentifier_resolvesUppercaseRecord() {
        DeviceRegistration reg = DeviceRegistration.builder()
                .id("dev-1")
                .deviceIdentifier("DEV-UPPER-01")
                .connectionStatus(DeviceConnectionStatus.OFFLINE)
                .build();

        when(repository.findById("dev-upper-01")).thenReturn(Optional.empty());
        when(repository.findByDroneIdAndRegistrationStatusNot("dev-upper-01", DeviceRegistrationStatus.REVOKED))
                .thenReturn(Optional.empty());
        when(repository.findByDeviceIdentifierIgnoreCaseAndRegistrationStatusNot(
                "dev-upper-01", DeviceRegistrationStatus.REVOKED))
                .thenReturn(Optional.of(reg));

        var result = service.processHeartbeat("dev-upper-01", new DeviceHeartbeatPostVm("sock-1"));

        assertThat(result.success()).isTrue();
        assertThat(reg.getConnectionStatus()).isEqualTo(DeviceConnectionStatus.ONLINE);
        verify(repository).save(reg);
    }
}
