package com.utm.safety.conflict.infrastructure.kafka;

import static com.utm.safety.conflict.infrastructure.kafka.ConflictFlightConformanceKafkaListenerConfig.FLIGHT_CONFORMANCE_LISTENER_CONTAINER_FACTORY;

import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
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
public class FlightConformanceEventConsumer extends BaseCdcConsumer<String, FlightConformanceBreachedEvent> {

    private final ConflictFlightConformanceHandler handler;

    @KafkaListener(
            id = "conflict-flight-conformance",
            groupId = "${utm.kafka.consumer.conflict-conformance-group-id:safety-conflict-conformance}",
            topics = "${utm.kafka.topic.flight-events:utm.flight.events}",
            containerFactory = FLIGHT_CONFORMANCE_LISTENER_CONTAINER_FACTORY
    )
    @RetrySupportDql(listenerContainerFactory = FLIGHT_CONFORMANCE_LISTENER_CONTAINER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) FlightConformanceBreachedEvent event,
            @Headers MessageHeaders headers) {
        processMessage(key, event, headers, this::onFlightConformanceEvent);
    }

    public void onFlightConformanceEvent(String key, FlightConformanceBreachedEvent event) {
        if (event == null) {
            return;
        }
        handler.handle(event);
    }
}
