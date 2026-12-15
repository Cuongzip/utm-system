package com.utm.registry.drone.infrastructure.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneCommand;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.Objects;

@Component
@Slf4j
public class DroneCommandEventPublisher {

    private static final String AGGREGATE_TYPE = "DroneCommand";
    private static final String DEFAULT_TOPIC = "utm.drone.commands";

    private final OutboxPublisher outboxPublisher;
    private final ObjectMapper objectMapper;
    private final String droneCommandsTopic;

    public DroneCommandEventPublisher(
            OutboxPublisher outboxPublisher,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            @Value("${utm.kafka.topic.drone-commands:utm.drone.commands}") String droneCommandsTopic) {
        this.outboxPublisher = Objects.requireNonNull(outboxPublisher, "outboxPublisher must not be null");
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
        this.droneCommandsTopic = (droneCommandsTopic != null && !droneCommandsTopic.isBlank())
                ? droneCommandsTopic.trim()
                : DEFAULT_TOPIC;
    }

    public void publishAfterCommit(DroneCommand command) {
        if (command == null || command.getDroneId() == null) {
            return;
        }
        String parametersJson = null;
        if (command.getParameters() != null) {
            try {
                parametersJson = objectMapper.writeValueAsString(command.getParameters());
            } catch (JsonProcessingException e) {
                log.warn("Failed to serialize command parameters for command {}: {}", command.getId(), e.getMessage());
            }
        }
        String commandTypeValue = command.getCommandType() != null ? command.getCommandType().getValue() : null;
        DroneCommandEvent event = new DroneCommandEvent(
                command.getId(),
                command.getDroneId(),
                command.getFlightId(),
                commandTypeValue,
                command.getPriority(),
                parametersJson,
                command.getStatus() != null ? command.getStatus().getValue() : null,
                ZonedDateTime.now());

        try {
            String payload = objectMapper.writeValueAsString(event);
            String eventType = command.getCommandType() != null ? command.getCommandType().name() : "COMMAND";
            outboxPublisher.publish(OutboxEvent.pending(
                    AGGREGATE_TYPE, event.droneId(), eventType, droneCommandsTopic, payload));
            log.info("Queued outbox DroneCommandEvent [{}] for drone {} (flight={}) to topic {}",
                    event.commandType(), event.droneId(), event.flightId(), droneCommandsTopic);
        } catch (Exception ex) {
            throw new IllegalStateException(
                    "Failed to publish outbox DroneCommandEvent for command " + command.getId(), ex);
        }
    }
}
