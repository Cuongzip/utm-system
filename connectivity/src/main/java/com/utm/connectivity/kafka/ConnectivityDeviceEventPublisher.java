package com.utm.connectivity.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.connectivity.model.DeviceRegistration;
import com.utm.contracts.event.DeviceLinkContractEvent;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Objects;

@Component
@Slf4j
public class ConnectivityDeviceEventPublisher {

    private static final String AGGREGATE_TYPE = "DeviceRegistration";

    private final OutboxPublisher outboxPublisher;
    private final ObjectMapper objectMapper;

    @Value("${utm.kafka.topic.device-events:utm.connectivity.device.events}")
    private String deviceEventsTopic = "utm.connectivity.device.events";

    @Autowired
    public ConnectivityDeviceEventPublisher(
            OutboxPublisher outboxPublisher,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this(outboxPublisher, objectMapperProvider != null
                ? objectMapperProvider.getIfAvailable(() -> CommonJacksonConfig.SHARED_MAPPER)
                : CommonJacksonConfig.SHARED_MAPPER);
    }

    public ConnectivityDeviceEventPublisher(OutboxPublisher outboxPublisher, ObjectMapper objectMapper) {
        this.outboxPublisher = Objects.requireNonNull(outboxPublisher, "outboxPublisher must not be null");
        this.objectMapper = objectMapper != null ? objectMapper : CommonJacksonConfig.SHARED_MAPPER;
    }

    public ConnectivityDeviceEventPublisher(OutboxPublisher outboxPublisher) {
        this(outboxPublisher, CommonJacksonConfig.SHARED_MAPPER);
    }

    public void publishDeviceBound(DeviceRegistration device) {
        publishEvent(DeviceLinkContractEvent.DEVICE_BOUND, device);
    }

    public void publishDeviceConnected(DeviceRegistration device) {
        publishEvent(DeviceLinkContractEvent.DEVICE_CONNECTED, device);
    }

    public void publishDeviceDisconnected(DeviceRegistration device) {
        publishEvent(DeviceLinkContractEvent.DEVICE_DISCONNECTED, device);
    }

    public void publishDeviceRevoked(DeviceRegistration device) {
        publishEvent(DeviceLinkContractEvent.DEVICE_REVOKED, device);
    }

    private void publishEvent(String eventType, DeviceRegistration device) {
        if (device == null
                || device.getDroneId() == null || device.getDroneId().isBlank()
                || device.getId() == null || device.getId().isBlank()) {
            return;
        }
        String droneId = device.getDroneId().trim();
        Instant now = Instant.now();
        Instant lastSeen = device.getLastSeenAt() != null ? device.getLastSeenAt().toInstant() : null;
        String connectionStatus = device.getConnectionStatus() != null
                ? device.getConnectionStatus().name()
                : "OFFLINE";
        String registrationStatus = device.getRegistrationStatus() != null
                ? device.getRegistrationStatus().name()
                : "ACTIVE";
        String protocol = (device.getSupportedProtocols() != null && !device.getSupportedProtocols().isEmpty())
                ? device.getSupportedProtocols().getFirst()
                : null;

        DeviceLinkContractEvent event = new DeviceLinkContractEvent(
                eventType,
                device.getId().trim(),
                droneId,
                device.getDeviceIdentifier(),
                protocol,
                connectionStatus,
                registrationStatus,
                lastSeen,
                now
        );
        try {
            String payload = objectMapper.writeValueAsString(event);
            outboxPublisher.publish(OutboxEvent.pending(
                    AGGREGATE_TYPE, droneId, eventType, deviceEventsTopic, payload));
            log.debug("Persisted outbox event {} for drone {} (device={})", eventType, droneId, device.getId());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize device link event " + eventType + " for drone " + droneId, ex);
        }
    }
}
