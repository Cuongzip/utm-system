package com.utm.safety.emergency.infrastructure.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.commonlibrary.kafka.event.EmergencyStateEvent;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxPublisher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;
import java.util.Map;
import java.util.UUID;

@Component
@Slf4j
public class EmergencyEventPublisher {

    private static final String AGGREGATE_TYPE = "EmergencyIncident";

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final OutboxPublisher outboxPublisher;
    private final ObjectMapper objectMapper;
    private final String emergencyEventsTopic;
    private final String droneCommandsTopic;

    public EmergencyEventPublisher(
            ObjectProvider<KafkaTemplate<String, Object>> kafkaTemplateProvider,
            ObjectProvider<OutboxPublisher> outboxPublisherProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            @Value("${utm.kafka.topic.emergency-events:utm.emergency.events}") String emergencyEventsTopic,
            @Value("${utm.kafka.topic.drone-commands:utm.drone.commands}") String droneCommandsTopic) {
        this.kafkaTemplate = kafkaTemplateProvider != null ? kafkaTemplateProvider.getIfAvailable() : null;
        this.outboxPublisher = outboxPublisherProvider != null ? outboxPublisherProvider.getIfAvailable() : null;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
        this.emergencyEventsTopic = (emergencyEventsTopic != null && !emergencyEventsTopic.isBlank())
                ? emergencyEventsTopic : "utm.emergency.events";
        this.droneCommandsTopic = (droneCommandsTopic != null && !droneCommandsTopic.isBlank())
                ? droneCommandsTopic : "utm.drone.commands";
    }

    public void publishStateEvent(String eventType, EmergencyIncident incident) {
        if (incident == null || (outboxPublisher == null && kafkaTemplate == null)) {
            return;
        }
        try {
            EmergencyStateEvent event = new EmergencyStateEvent(
                    eventType,
                    incident.getId(),
                    incident.getIncidentNumber(),
                    incident.getDroneId(),
                    incident.getFlightId(),
                    incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : null,
                    incident.getSeverity() != null ? incident.getSeverity().getValue() : null,
                    incident.getStatus() != null ? incident.getStatus().getValue() : null,
                    incident.getResponseAction() != null ? incident.getResponseAction().name() : null,
                    incident.getMessage(),
                    ZonedDateTime.now());
            String key = incident.getDroneId() != null ? incident.getDroneId() : incident.getId();
            if (outboxPublisher != null) {
                String payload = objectMapper.writeValueAsString(event);
                outboxPublisher.publish(OutboxEvent.pending(AGGREGATE_TYPE, key, eventType, emergencyEventsTopic, payload));
            } else {
                kafkaTemplate.send(emergencyEventsTopic, key, event);
            }
        } catch (Exception ex) {
            log.warn("Failed to publish EmergencyStateEvent [{}] for incident {}: {}",
                    eventType, incident.getId(), ex.getMessage());
        }
    }

    public void publishP0DroneCommand(
            EmergencyIncident incident,
            ResponseAction action,
            Map<String, Object> parameters) {
        if (incident == null || action == null || action == ResponseAction.NONE
                || incident.getDroneId() == null || (outboxPublisher == null && kafkaTemplate == null)) {
            return;
        }
        try {
            String paramsJson = (parameters != null && !parameters.isEmpty())
                    ? objectMapper.writeValueAsString(parameters)
                    : "{}";
            String mappedCommandType = switch (action) {
                case RTH -> "RTL";
                case DIVERT -> "GOTO";
                case DESCEND, CLIMB -> "SET_ALTITUDE";
                case ESTOP -> "EMERGENCY_STOP";
                default -> action.name();
            };
            DroneCommandEvent cmdEvent = new DroneCommandEvent(
                    UUID.randomUUID().toString(),
                    incident.getDroneId(),
                    incident.getFlightId(),
                    mappedCommandType,
                    0,
                    paramsJson,
                    "SENT",
                    ZonedDateTime.now());
            if (outboxPublisher != null) {
                String payload = objectMapper.writeValueAsString(cmdEvent);
                outboxPublisher.publish(OutboxEvent.pending(
                        "DroneCommand", incident.getDroneId(), mappedCommandType, droneCommandsTopic, payload));
            } else {
                kafkaTemplate.send(droneCommandsTopic, incident.getDroneId(), cmdEvent);
            }
        } catch (Exception ex) {
            log.warn("Failed to publish P0 DroneCommandEvent for incident {}: {}", incident.getId(), ex.getMessage());
        }
    }
}
