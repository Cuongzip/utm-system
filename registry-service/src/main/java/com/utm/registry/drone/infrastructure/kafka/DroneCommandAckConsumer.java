package com.utm.registry.drone.infrastructure.kafka;

import static com.utm.registry.drone.infrastructure.kafka.DroneCommandAckKafkaListenerConfig.DRONE_COMMAND_ACK_LISTENER_FACTORY;

import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.commonlibrary.kafka.event.DroneCommandAckEvent;
import com.utm.registry.drone.application.DroneCommandAckHandler;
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
public class DroneCommandAckConsumer extends BaseCdcConsumer<String, DroneCommandAckEvent> {

    private final DroneCommandAckHandler droneCommandAckHandler;

    @KafkaListener(
            id = "drone-command-ack-consumer",
            groupId = "${utm.kafka.consumer.drone-group-id:registry-drone-service}",
            topics = "${utm.kafka.topic.drone-command-acks:utm.drone.command.acks}",
            containerFactory = DRONE_COMMAND_ACK_LISTENER_FACTORY
    )
    @RetrySupportDql(listenerContainerFactory = DRONE_COMMAND_ACK_LISTENER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) DroneCommandAckEvent ack,
            @Headers MessageHeaders headers
    ) {
        processMessage(key, ack, headers, droneCommandAckHandler::onCommandAckReceived);
    }
}
