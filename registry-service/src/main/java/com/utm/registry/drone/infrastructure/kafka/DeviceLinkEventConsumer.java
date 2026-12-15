package com.utm.registry.drone.infrastructure.kafka;

import static com.utm.registry.drone.infrastructure.kafka.DeviceLinkKafkaListenerConfig.DEVICE_LINK_LISTENER_CONTAINER_FACTORY;

import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.contracts.event.DeviceLinkContractEvent;
import com.utm.registry.drone.application.DroneDeviceLinkProjectionHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class DeviceLinkEventConsumer extends BaseCdcConsumer<String, DeviceLinkContractEvent> {

    private final DroneDeviceLinkProjectionHandler handler;

    @KafkaListener(
            id = "drone-device-link-projection",
            groupId = "${utm.kafka.consumer.drone-group-id:registry-drone-service}",
            topics = "${utm.kafka.topic.device-events:utm.connectivity.device.events}",
            containerFactory = DEVICE_LINK_LISTENER_CONTAINER_FACTORY
    )
    @RetrySupportDql(listenerContainerFactory = DEVICE_LINK_LISTENER_CONTAINER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) DeviceLinkContractEvent event,
            @Headers MessageHeaders headers) {
        processMessage(key, event, headers, this::onDeviceLinkEvent);
    }

    public void onDeviceLinkEvent(String key, DeviceLinkContractEvent event) {
        if (event == null) {
            return;
        }
        handler.handle(event);
    }
}
