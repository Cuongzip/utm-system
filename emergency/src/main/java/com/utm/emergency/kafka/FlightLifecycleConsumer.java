package com.utm.emergency.kafka;

import static com.utm.emergency.kafka.FlightKafkaListenerConfig.FLIGHT_LIFECYCLE_LISTENER_CONTAINER_FACTORY;

import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.commonlibrary.kafka.event.EmergencyStateEvent;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.emergency.mapper.EmergencyIncidentMapper;
import com.utm.emergency.model.EmergencyIncident;
import com.utm.emergency.model.IncidentTimelineEntry;
import com.utm.emergency.model.enumeration.IncidentStatus;
import com.utm.emergency.repository.EmergencyIncidentRepository;
import com.utm.emergency.service.DecisionEngineService;
import com.utm.emergency.service.EmergencyIncidentServiceImpl;
import com.utm.emergency.service.client.AlertClientService;
import com.utm.emergency.viewmodel.incident.EmergencyIncidentVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class FlightLifecycleConsumer extends BaseCdcConsumer<String, FlightLifecycleEvent> {

    private final EmergencyIncidentRepository incidentRepository;
    private final EmergencyIncidentMapper incidentMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final DecisionEngineService decisionEngine;
    private final AlertClientService alertClient;
    private final EmergencyEventPublisher emergencyEventPublisher;
    private final TransactionTemplate transactionTemplate;

    public FlightLifecycleConsumer(
            EmergencyIncidentRepository incidentRepository,
            EmergencyIncidentMapper incidentMapper,
            SimpMessagingTemplate messagingTemplate,
            DecisionEngineService decisionEngine,
            AlertClientService alertClient) {
        this(incidentRepository, incidentMapper, messagingTemplate, decisionEngine, alertClient, null, null);
    }

    public FlightLifecycleConsumer(
            EmergencyIncidentRepository incidentRepository,
            EmergencyIncidentMapper incidentMapper,
            SimpMessagingTemplate messagingTemplate,
            DecisionEngineService decisionEngine,
            AlertClientService alertClient,
            EmergencyEventPublisher emergencyEventPublisher) {
        this(incidentRepository, incidentMapper, messagingTemplate, decisionEngine, alertClient,
                emergencyEventPublisher, null);
    }

    @Autowired
    public FlightLifecycleConsumer(
            EmergencyIncidentRepository incidentRepository,
            EmergencyIncidentMapper incidentMapper,
            SimpMessagingTemplate messagingTemplate,
            DecisionEngineService decisionEngine,
            AlertClientService alertClient,
            @Autowired(required = false) EmergencyEventPublisher emergencyEventPublisher,
            @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.incidentRepository = incidentRepository;
        this.incidentMapper = incidentMapper;
        this.messagingTemplate = messagingTemplate;
        this.decisionEngine = decisionEngine;
        this.alertClient = alertClient;
        this.emergencyEventPublisher = emergencyEventPublisher;
        this.transactionTemplate = transactionTemplate;
    }

    @KafkaListener(id = "emergency-flight-lifecycle", groupId = "${spring.kafka.consumer.group-id:emergency-service}", topics = "${utm.kafka.topic.flight-events:utm.flight.events}", containerFactory = FLIGHT_LIFECYCLE_LISTENER_CONTAINER_FACTORY)
    @RetrySupportDql(listenerContainerFactory = FLIGHT_LIFECYCLE_LISTENER_CONTAINER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) FlightLifecycleEvent event,
            @Headers MessageHeaders headers) {
        processMessage(key, event, headers, this::onFlightEventReceived);
    }

    public void onFlightEventReceived(String key, FlightLifecycleEvent event) {
        if (event == null || event.flightId() == null || event.flightId().isBlank() || event.eventType() == null) {
            return;
        }
        boolean terminalSafeEvent = FlightLifecycleEvent.FLIGHT_COMPLETED.equals(event.eventType())
                || FlightLifecycleEvent.FLIGHT_CANCELLED.equals(event.eventType());
        if (!terminalSafeEvent) {
            return;
        }

        List<ResolvedIncidentNotification> notifications = executeInTransaction(() -> resolveOpenIncidentsInTx(event));
        if (notifications == null || notifications.isEmpty()) {
            return;
        }

        runAfterCommit(() -> {
            for (ResolvedIncidentNotification item : notifications) {
                if (emergencyEventPublisher != null) {
                    emergencyEventPublisher.publishStateEvent(EmergencyStateEvent.INCIDENT_RESOLVED, item.incident());
                }
                if (alertClient != null) {
                    alertClient.resolveAlertsByIncident(item.incident().getId(), item.notes());
                }
                EmergencyIncidentVm vm = item.vm();
                messagingTemplate.convertAndSend("/topic/emergency/incidents", vm);
                if (vm.droneId() != null && !vm.droneId().isBlank()) {
                    messagingTemplate.convertAndSend("/topic/emergency/drone/" + vm.droneId(), vm);
                }
                if (vm.flightId() != null && !vm.flightId().isBlank()) {
                    messagingTemplate.convertAndSend("/topic/emergency/flight/" + vm.flightId(), vm);
                }
                log.info("Auto-resolved emergency incident {} upon {} for flight {}",
                        item.incident().getId(), event.eventType(), event.flightId());
            }
        });
    }

    private List<ResolvedIncidentNotification> resolveOpenIncidentsInTx(FlightLifecycleEvent event) {
        List<EmergencyIncident> openIncidents = incidentRepository.findByFlightIdAndStatusIn(
                event.flightId(), EmergencyIncidentServiceImpl.OPEN_STATUSES);
        if (openIncidents.isEmpty()) {
            return List.of();
        }

        ZonedDateTime now = ZonedDateTime.now();
        String notes = "Auto-resolved upon flight event " + event.eventType()
                + (event.actualLandingHubId() != null ? " at hub " + event.actualLandingHubId() : "");
        Map<String, Object> timelineData = Map.of(
                "flightEvent", event.eventType(),
                "flightId", event.flightId(),
                "landingHubId", event.actualLandingHubId() != null ? event.actualLandingHubId() : "");
        for (EmergencyIncident incident : openIncidents) {
            if (decisionEngine != null) {
                decisionEngine.cancelPendingConfirmation(incident.getId());
            }
            incident.setStatus(IncidentStatus.RESOLVED);
            incident.setResolvedAt(now);
            incident.setResolvedBy("system");
            incident.setResolutionNotes(notes);
            appendTimeline(incident, "action_completed", timelineData);
        }

        List<EmergencyIncident> savedIncidents = incidentRepository.saveAll(openIncidents);
        List<EmergencyIncident> resolved = (savedIncidents != null && !savedIncidents.isEmpty())
                ? savedIncidents
                : openIncidents;
        return resolved.stream()
                .map(saved -> new ResolvedIncidentNotification(saved, incidentMapper.toVm(saved), notes))
                .toList();
    }

    private <T> T executeInTransaction(java.util.function.Supplier<T> work) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> work.get());
        }
        return work.get();
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private record ResolvedIncidentNotification(
            EmergencyIncident incident,
            EmergencyIncidentVm vm,
            String notes
    ) {
    }

    private void appendTimeline(EmergencyIncident incident, String event, Map<String, Object> data) {
        List<IncidentTimelineEntry> timeline = incident.getTimeline() != null
                ? new ArrayList<>(incident.getTimeline())
                : new ArrayList<>();
        timeline.add(new IncidentTimelineEntry(ZonedDateTime.now().toString(), event, data));
        incident.setTimeline(timeline);
    }
}
