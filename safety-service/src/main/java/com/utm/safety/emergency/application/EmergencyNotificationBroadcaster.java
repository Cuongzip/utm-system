package com.utm.safety.emergency.application;

import com.utm.commonlibrary.kafka.event.EmergencyStateEvent;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyNotificationVm;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.safety.emergency.infrastructure.kafka.EmergencyEventPublisher;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.time.ZonedDateTime;

@Component
public class EmergencyNotificationBroadcaster {

    private final EmergencyIncidentMapper incidentMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final EmergencyProtocolMatcher protocolMatcher;
    private final EmergencyEventPublisher emergencyEventPublisher;
    private final EmergencyTransactionSupport txSupport;

    public EmergencyNotificationBroadcaster(
            EmergencyIncidentMapper incidentMapper,
            SimpMessagingTemplate messagingTemplate,
            EmergencyProtocolMatcher protocolMatcher,
            ObjectProvider<EmergencyEventPublisher> emergencyEventPublisherProvider,
            EmergencyTransactionSupport txSupport) {
        this.incidentMapper = incidentMapper;
        this.messagingTemplate = messagingTemplate;
        this.protocolMatcher = protocolMatcher;
        this.emergencyEventPublisher = emergencyEventPublisherProvider != null
                ? emergencyEventPublisherProvider.getIfAvailable()
                : null;
        this.txSupport = txSupport;
    }

    public void broadcastDecisionIncident(EmergencyIncident incident) {
        EmergencyIncidentVm vm = incidentMapper.toVm(incident);
        int priority = protocolMatcher.notificationPriorityFor(incident.getEmergencyType());
        boolean playAlarm = isAlarmSeverity(incident.getSeverity());
        EmergencyNotificationVm notification = buildNotification(
                incident, priority, playAlarm, incident.getStatus() == IncidentStatus.PENDING_CONFIRMATION);
        boolean publishCreated = emergencyEventPublisher != null
                && EmergencyIncidentServiceImpl.OPEN_STATUSES.contains(incident.getStatus());
        txSupport.runAfterCommit(() -> {
            if (publishCreated) {
                emergencyEventPublisher.publishStateEvent(EmergencyStateEvent.INCIDENT_CREATED, incident);
            }
            sendVmAndNotification(vm, notification, incident.getDroneId(), incident.getFlightId());
        });
    }

    public void broadcastExecutionIncident(EmergencyIncident incident) {
        EmergencyIncidentVm vm = incidentMapper.toVm(incident);
        boolean playAlarm = isAlarmSeverity(incident.getSeverity());
        EmergencyNotificationVm notification = buildNotification(incident, playAlarm ? 1 : 50, playAlarm, false);
        txSupport.runAfterCommit(() -> {
            if (emergencyEventPublisher != null) {
                emergencyEventPublisher.publishStateEvent(EmergencyStateEvent.INCIDENT_CREATED, incident);
            }
            sendVmAndNotification(vm, notification, incident.getDroneId(), incident.getFlightId());
        });
    }

    public void broadcastIncidentVm(EmergencyIncidentVm vm, String droneId, String flightId) {
        messagingTemplate.convertAndSend("/topic/emergency/incidents", vm);
        if (droneId != null && !droneId.isBlank()) {
            messagingTemplate.convertAndSend("/topic/emergency/drone/" + droneId, vm);
        }
        if (flightId != null && !flightId.isBlank()) {
            messagingTemplate.convertAndSend("/topic/emergency/flight/" + flightId, vm);
        }
    }

    public void publishResolvedEvent(EmergencyIncident incident) {
        if (emergencyEventPublisher != null) {
            emergencyEventPublisher.publishStateEvent(EmergencyStateEvent.INCIDENT_RESOLVED, incident);
        }
    }

    public void publishP0DroneCommand(
            EmergencyIncident incident,
            com.utm.safety.emergency.domain.model.ResponseAction action,
            java.util.Map<String, Object> extraParams) {
        if (emergencyEventPublisher != null) {
            emergencyEventPublisher.publishP0DroneCommand(incident, action, extraParams);
        }
    }

    private void sendVmAndNotification(
            EmergencyIncidentVm vm, EmergencyNotificationVm notification, String droneId, String flightId) {
        messagingTemplate.convertAndSend("/topic/emergency/incidents", vm);
        messagingTemplate.convertAndSend("/topic/emergency/notifications", notification);
        if (droneId != null && !droneId.isBlank()) {
            messagingTemplate.convertAndSend("/topic/emergency/drone/" + droneId, vm);
        }
        if (flightId != null && !flightId.isBlank()) {
            messagingTemplate.convertAndSend("/topic/emergency/flight/" + flightId, vm);
        }
    }

    private static boolean isAlarmSeverity(EmergencySeverity severity) {
        return severity == EmergencySeverity.EMERGENCY || severity == EmergencySeverity.CRITICAL;
    }

    private static EmergencyNotificationVm buildNotification(
            EmergencyIncident incident, int priority, boolean playAlarm, boolean awaitingConfirm) {
        return new EmergencyNotificationVm(
                incident.getId(),
                incident.getIncidentNumber(),
                incident.getDroneId(),
                incident.getFlightId(),
                incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : null,
                incident.getSeverity() != null ? incident.getSeverity().getValue() : null,
                incident.getStatus() != null ? incident.getStatus().getValue() : null,
                incident.getResponseAction() != null ? incident.getResponseAction().name() : null,
                priority,
                playAlarm,
                awaitingConfirm,
                incident.getConfirmationTimeoutAt(),
                incident.getId() != null ? "/emergency/incidents/" + incident.getId() : "/emergency",
                incident.getMessage(),
                ZonedDateTime.now());
    }
}
