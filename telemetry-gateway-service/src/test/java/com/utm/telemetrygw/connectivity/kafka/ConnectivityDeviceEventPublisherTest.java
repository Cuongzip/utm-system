package com.utm.telemetrygw.connectivity.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.contracts.event.DeviceLinkContractEvent;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: ConnectivityDeviceEventPublisher Outbox")
class ConnectivityDeviceEventPublisherTest {

    @Mock
    private OutboxPublisher outboxPublisher;

    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;

    @Test
    @DisplayName("Should publish DeviceLinkContractEvent via OutboxPublisher for drone-bound device changes")
    void publishDeviceConnected_persistsOutboxEvent() throws Exception {
        ConnectivityDeviceEventPublisher publisher = new ConnectivityDeviceEventPublisher(
                outboxPublisher, null, "utm.connectivity.device.events");
        DeviceRegistration device = DeviceRegistration.builder()
                .id("dev-1")
                .droneId("drone-1")
                .deviceIdentifier("PX4-SN-01")
                .supportedProtocols(List.of("MAVLINK"))
                .connectionStatus(DeviceConnectionStatus.ONLINE)
                .registrationStatus(DeviceRegistrationStatus.ACTIVE)
                .lastSeenAt(ZonedDateTime.parse("2026-12-13T12:00:00Z"))
                .build();

        publisher.publishDeviceConnected(device);

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxPublisher).publish(captor.capture());

        OutboxEvent outbox = captor.getValue();
        assertThat(outbox.aggregateType()).isEqualTo("DeviceRegistration");
        assertThat(outbox.aggregateId()).isEqualTo("drone-1");
        assertThat(outbox.topic()).isEqualTo("utm.connectivity.device.events");
        assertThat(outbox.eventType()).isEqualTo(DeviceLinkContractEvent.DEVICE_CONNECTED);

        DeviceLinkContractEvent payload = objectMapper.readValue(outbox.payload(), DeviceLinkContractEvent.class);
        assertThat(payload.deviceId()).isEqualTo("dev-1");
        assertThat(payload.deviceIdentifier()).isEqualTo("PX4-SN-01");
        assertThat(payload.connectionStatus()).isEqualTo("ONLINE");
        assertThat(payload.registrationStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("Should fail fast when OutboxPublisher dependency is missing")
    void constructor_nullOutboxPublisher_throwsNullPointerException() {
        assertThatThrownBy(() -> new ConnectivityDeviceEventPublisher(null, null, "utm.connectivity.device.events"))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("outboxPublisher");
    }
}
