package com.utm.registry.hub.infrastructure.kafka;

import static com.utm.registry.hub.infrastructure.kafka.HubFlightKafkaListenerConfig.HUB_FLIGHT_LISTENER_CONTAINER_FACTORY;

import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.registry.hub.application.HubFlightProjectionHandler;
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
public class HubFlightLifecycleConsumer extends BaseCdcConsumer<String, FlightLifecycleContractEvent> {

    private final HubFlightProjectionHandler handler;

    @KafkaListener(
            id = "hub-flight-projection",
            groupId = "${utm.kafka.consumer.hub-group-id:registry-hub-service}",
            topics = "${utm.kafka.topic.flight-events:utm.flight.events}",
            containerFactory = HUB_FLIGHT_LISTENER_CONTAINER_FACTORY
    )
    @RetrySupportDql(listenerContainerFactory = HUB_FLIGHT_LISTENER_CONTAINER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) FlightLifecycleContractEvent event,
            @Headers MessageHeaders headers) {
        processMessage(key, event, headers, this::onFlightEventReceived);
    }

    public void onFlightEventReceived(String key, FlightLifecycleContractEvent event) {
        if (event == null) {
            return;
        }
        handler.handle(event);
    }
}
