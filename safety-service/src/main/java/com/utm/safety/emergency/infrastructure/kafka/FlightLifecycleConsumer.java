package com.utm.safety.emergency.infrastructure.kafka;

import static com.utm.safety.emergency.infrastructure.kafka.FlightKafkaListenerConfig.FLIGHT_LIFECYCLE_LISTENER_CONTAINER_FACTORY;

import com.utm.commonlibrary.kafka.cdc.BaseCdcConsumer;
import com.utm.commonlibrary.kafka.cdc.RetrySupportDql;
import com.utm.commonlibrary.kafka.event.EmergencyStateEvent;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.application.DecisionEngineService;
import com.utm.safety.emergency.application.EmergencyIncidentServiceImpl;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.IncidentTimelineEntry;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Headers;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

@Slf4j
@Service
public class FlightLifecycleConsumer extends BaseCdcConsumer<String, FlightLifecycleEvent> {

    private final EmergencyIncidentRepository incidentRepository;
    private final EmergencyIncidentMapper incidentMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final DecisionEngineService decisionEngine;
    private final AlertCommandPort alertPort;
    private final EmergencyEventPublisher emergencyEventPublisher;
    private final TransactionTemplate transactionTemplate;

    public FlightLifecycleConsumer(
            EmergencyIncidentRepository incidentRepository,
            EmergencyIncidentMapper incidentMapper,
            SimpMessagingTemplate messagingTemplate,
            DecisionEngineService decisionEngine,
            AlertCommandPort alertPort,
            ObjectProvider<EmergencyEventPublisher> emergencyEventPublisherProvider,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.incidentRepository = incidentRepository;
        this.incidentMapper = incidentMapper;
        this.messagingTemplate = messagingTemplate;
        this.decisionEngine = decisionEngine;
        this.alertPort = alertPort;
        this.emergencyEventPublisher = emergencyEventPublisherProvider != null
                ? emergencyEventPublisherProvider.getIfAvailable() : null;
        this.transactionTemplate = transactionTemplateProvider != null
                ? transactionTemplateProvider.getIfAvailable() : null;
    }

    @KafkaListener(
            id = "emergency-flight-lifecycle",
            groupId = "${utm.kafka.consumer.emergency-flight-lifecycle-group-id:safety-emergency-flight-lifecycle}",
            topics = "${utm.kafka.topic.flight-events:utm.flight.events}",
            containerFactory = FLIGHT_LIFECYCLE_LISTENER_CONTAINER_FACTORY)
    @RetrySupportDql(listenerContainerFactory = FLIGHT_LIFECYCLE_LISTENER_CONTAINER_FACTORY)
    public void processMessage(
            @Header(value = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Payload(required = false) FlightLifecycleEvent event,
            @Headers MessageHeaders headers) {
        processMessage(key, event, headers, this::onFlightEventReceived);
    }

    public void onFlightEventReceived(String key, FlightLifecycleEvent event) {
        if (event == null || event.flightId() == null || event.flightId().isBlank() || event.eventType() == null) return;
        boolean terminalSafeEvent = FlightLifecycleEvent.FLIGHT_COMPLETED.equals(event.eventType())
                || FlightLifecycleEvent.FLIGHT_CANCELLED.equals(event.eventType());
        if (!terminalSafeEvent) return;

        List<ResolvedIncidentNotification> notifications = executeInTransaction(() -> resolveOpenIncidentsInTx(event));
        if (notifications == null || notifications.isEmpty()) return;

        runAfterCommit(() -> {
            for (ResolvedIncidentNotification item : notifications) {
                if (emergencyEventPublisher != null) {
                    emergencyEventPublisher.publishStateEvent(EmergencyStateEvent.INCIDENT_RESOLVED, item.incident());
                }
                if (alertPort != null) {
                    alertPort.resolveByIncidentId(item.incident().getId(), item.notes());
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
        if (openIncidents.isEmpty()) return List.of();

        ZonedDateTime now = ZonedDateTime.now();
        String notes = "Auto-resolved upon flight event " + event.eventType()
                + (event.actualLandingHubId() != null ? " at hub " + event.actualLandingHubId() : "");
        Map<String, Object> timelineData = Map.of(
                "flightEvent", event.eventType(),
                "flightId", event.flightId(),
                "landingHubId", event.actualLandingHubId() != null ? event.actualLandingHubId() : "");
        for (EmergencyIncident incident : openIncidents) {
            if (decisionEngine != null) decisionEngine.cancelPendingConfirmation(incident.getId());
            incident.setStatus(IncidentStatus.RESOLVED);
            incident.setResolvedAt(now);
            incident.setResolvedBy("system");
            incident.setResolutionNotes(notes);
            appendTimeline(incident, "action_completed", timelineData);
        }
        List<EmergencyIncident> savedIncidents = incidentRepository.saveAll(openIncidents);
        List<EmergencyIncident> resolved = (savedIncidents != null && !savedIncidents.isEmpty()) ? savedIncidents : openIncidents;
        return resolved.stream().map(saved -> new ResolvedIncidentNotification(saved, incidentMapper.toVm(saved), notes)).toList();
    }

    private <T> T executeInTransaction(Supplier<T> work) {
        return transactionTemplate != null ? transactionTemplate.execute(status -> work.get()) : work.get();
    }

    private void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    SecurityContext callerContext = SecurityContextHolder.getContext();
                    try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                        CompletableFuture.runAsync(() -> {
                            try {
                                if (callerContext != null) {
                                    SecurityContextHolder.setContext(callerContext);
                                } else {
                                    SecurityContextHolder.clearContext();
                                }
                                action.run();
                            } finally {
                                SecurityContextHolder.clearContext();
                            }
                        }, executor).join();
                    }
                }
            });
        } else {
            action.run();
        }
    }

    private record ResolvedIncidentNotification(EmergencyIncident incident, EmergencyIncidentVm vm, String notes) {
    }

    private void appendTimeline(EmergencyIncident incident, String event, Map<String, Object> data) {
        List<IncidentTimelineEntry> timeline = incident.getTimeline() != null
                ? new ArrayList<>(incident.getTimeline()) : new ArrayList<>();
        timeline.add(new IncidentTimelineEntry(ZonedDateTime.now().toString(), event, data));
        incident.setTimeline(timeline);
    }
}
