package com.utm.telemetrygw.connectivity.infrastructure.kafka;

import com.utm.commonlibrary.kafka.event.DroneCommandAckEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;

@Component
@Slf4j
public class CommandAckPublisher {

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final String commandAcksTopic;

    public CommandAckPublisher(
            KafkaTemplate<String, Object> kafkaTemplate,
            @Value("${utm.kafka.topic.drone-command-acks:utm.drone.command.acks}") String commandAcksTopic) {
        this.kafkaTemplate = kafkaTemplate;
        this.commandAcksTopic = commandAcksTopic;
    }

    public void publishAck(
            String commandId,
            String droneId,
            String flightId,
            String commandType,
            String status,
            int retryCount,
            String message) {
        if (kafkaTemplate == null || commandId == null || droneId == null) {
            return;
        }
        try {
            DroneCommandAckEvent ack = new DroneCommandAckEvent(
                    commandId,
                    droneId,
                    flightId,
                    commandType,
                    status,
                    retryCount,
                    message,
                    ZonedDateTime.now(ZoneOffset.UTC));
            var future = kafkaTemplate.send(commandAcksTopic, droneId, ack);
            if (future != null) {
                future.whenComplete((res, ex) -> {
                    if (ex != null) {
                        log.error("Async Kafka send failed for DroneCommandAckEvent {} (topic={}): {}",
                                commandId, commandAcksTopic, ex.getMessage());
                    }
                });
            }
        } catch (Exception ex) {
            log.warn("Failed to publish DroneCommandAckEvent for command {}: {}", commandId, ex.getMessage());
        }
    }
}
