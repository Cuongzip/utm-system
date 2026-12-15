package com.utm.emergency;

import com.utm.emergency.application.BlackboxRecordingUseCase;
import com.utm.emergency.application.BlackboxServiceImpl;
import com.utm.emergency.application.DecisionEngineService;
import com.utm.emergency.application.DecisionEngineServiceImpl;
import com.utm.emergency.application.EmergencyAlertPayloadBuilder;
import com.utm.emergency.application.EmergencyDecisionUseCase;
import com.utm.emergency.application.EmergencyDiversionPlanner;
import com.utm.emergency.application.EmergencyExecutionUseCase;
import com.utm.emergency.application.EmergencyIncidentAnalyticsUseCase;
import com.utm.emergency.application.EmergencyIncidentLifecycleUseCase;
import com.utm.emergency.application.EmergencyIncidentService;
import com.utm.emergency.application.EmergencyIncidentServiceImpl;
import com.utm.emergency.application.EmergencyManeuverArbitrator;
import com.utm.emergency.application.EmergencyNotificationBroadcaster;
import com.utm.emergency.application.EmergencyTransactionSupport;
import com.utm.emergency.application.PendingActionTimerRegistry;
import com.utm.emergency.application.PendingConfirmationUseCase;
import com.utm.emergency.application.ResponseExecutorService;
import com.utm.emergency.application.ResponseExecutorServiceImpl;
import com.utm.emergency.application.TelemetryAnomalyDetectionUseCase;
import com.utm.emergency.application.port.AdsbFeedReader;
import com.utm.emergency.domain.model.PendingActionStatus;
import com.utm.emergency.domain.policy.ContingencyActionValidator;
import com.utm.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.emergency.domain.policy.TelemetryAnomalyDetector;
import com.utm.emergency.infrastructure.client.AirspaceClientService;
import com.utm.emergency.infrastructure.client.AlertClientService;
import com.utm.emergency.infrastructure.client.DroneClientService;
import com.utm.emergency.infrastructure.client.FlightClientService;
import com.utm.emergency.infrastructure.client.HubClientService;
import com.utm.emergency.infrastructure.client.TelemetryClientService;
import com.utm.emergency.infrastructure.kafka.EmergencyEventPublisher;
import com.utm.emergency.infrastructure.kafka.FlightLifecycleConsumer;
import com.utm.emergency.infrastructure.kafka.TelemetryEmergencyDetectorConsumer;
import com.utm.emergency.infrastructure.mapper.BlackboxEntryMapper;
import com.utm.emergency.infrastructure.mapper.EmergencyConfigMapper;
import com.utm.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.emergency.infrastructure.mapper.EmergencyProtocolMapper;
import com.utm.emergency.infrastructure.persistence.entity.EmergencyPendingAction;
import com.utm.emergency.infrastructure.persistence.repository.BlackboxEntryRepository;
import com.utm.emergency.infrastructure.persistence.repository.EmergencyConfigRepository;
import com.utm.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import com.utm.emergency.infrastructure.persistence.repository.EmergencyPendingActionRepository;
import com.utm.emergency.infrastructure.persistence.repository.EmergencyProtocolRepository;
import com.utm.emergency.infrastructure.redis.RedisEmergencyDetectorStateStore;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Proxy;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class EmergencyTestAssembler {

    private EmergencyTestAssembler() {
    }

    public static DecisionEngineServiceImpl assembleDecisionEngine(
            EmergencyIncidentRepository incidentRepo,
            EmergencyProtocolRepository protocolRepo,
            EmergencyConfigRepository configRepo,
            EmergencyConfigMapper configMapper,
            EmergencyIncidentMapper incidentMapper,
            EmergencyProtocolMapper protocolMapper,
            AlertClientService alertClient,
            SimpMessagingTemplate messagingTemplate,
            ResponseExecutorService responseExecutorService,
            TransactionTemplate transactionTemplate,
            EmergencyEventPublisher emergencyEventPublisher,
            FlightClientService flightClient) {
        EmergencyPendingActionRepository pendingRepo = inMemoryPendingActionRepository();
        EmergencyProtocolMatcher matcher = new EmergencyProtocolMatcher();
        EmergencyTransactionSupport txSupport = new EmergencyTransactionSupport(providerOf(transactionTemplate));
        EmergencyAlertPayloadBuilder alertBuilder = new EmergencyAlertPayloadBuilder(matcher);
        EmergencyNotificationBroadcaster broadcaster = new EmergencyNotificationBroadcaster(
                incidentMapper, messagingTemplate, matcher, providerOf(emergencyEventPublisher), txSupport);
        PendingActionTimerRegistry timerRegistry = new PendingActionTimerRegistry(pendingRepo, incidentRepo);
        PendingConfirmationUseCase pendingUseCase = new PendingConfirmationUseCase(
                pendingRepo, incidentRepo, incidentMapper, protocolMapper, alertClient,
                messagingTemplate, responseExecutorService, matcher, alertBuilder, broadcaster, txSupport, timerRegistry);
        EmergencyManeuverArbitrator arbitrator = new EmergencyManeuverArbitrator(
                incidentRepo, alertClient, matcher, alertBuilder, broadcaster, txSupport);
        EmergencyDecisionUseCase decisionUseCase = new EmergencyDecisionUseCase(
                protocolRepo, configRepo, configMapper, alertClient, messagingTemplate,
                responseExecutorService, providerOf(flightClient), matcher, alertBuilder,
                arbitrator, pendingUseCase, txSupport);
        return new DecisionEngineServiceImpl(decisionUseCase, pendingUseCase);
    }

    public static ResponseExecutorServiceImpl assembleResponseExecutor(
            EmergencyIncidentRepository incidentRepo,
            BlackboxEntryRepository blackboxRepo,
            DroneClientService droneClient,
            FlightClientService flightClient,
            HubClientService hubClient,
            TelemetryClientService telemetryClient,
            EmergencyIncidentMapper incidentMapper,
            BlackboxEntryMapper blackboxMapper,
            SimpMessagingTemplate messagingTemplate,
            EmergencyEventPublisher emergencyEventPublisher,
            AirspaceClientService airspaceClient,
            TransactionTemplate transactionTemplate) {
        EmergencyProtocolMatcher matcher = new EmergencyProtocolMatcher();
        ContingencyActionValidator validator = new ContingencyActionValidator();
        EmergencyTransactionSupport txSupport = new EmergencyTransactionSupport(providerOf(transactionTemplate));
        EmergencyNotificationBroadcaster broadcaster = new EmergencyNotificationBroadcaster(
                incidentMapper, messagingTemplate, matcher, providerOf(emergencyEventPublisher), txSupport);
        BlackboxRecordingUseCase blackboxUseCase = new BlackboxRecordingUseCase(
                blackboxRepo, blackboxMapper, messagingTemplate, txSupport,
                providerOf(incidentRepo), providerOf(telemetryClient));
        EmergencyDiversionPlanner planner = new EmergencyDiversionPlanner(
                hubClient, telemetryClient, providerOf(airspaceClient), validator);
        EmergencyExecutionUseCase execUseCase = new EmergencyExecutionUseCase(
                incidentRepo, droneClient, flightClient, hubClient, telemetryClient,
                planner, blackboxUseCase, broadcaster, txSupport);
        return new ResponseExecutorServiceImpl(execUseCase);
    }

    public static EmergencyIncidentServiceImpl assembleIncidentService(
            EmergencyIncidentRepository incidentRepo,
            EmergencyIncidentMapper incidentMapper,
            SimpMessagingTemplate messagingTemplate,
            DecisionEngineService decisionEngine,
            AlertClientService alertClient,
            EmergencyEventPublisher emergencyEventPublisher,
            TransactionTemplate transactionTemplate) {
        EmergencyProtocolMatcher matcher = new EmergencyProtocolMatcher();
        EmergencyTransactionSupport txSupport = new EmergencyTransactionSupport(providerOf(transactionTemplate));
        EmergencyNotificationBroadcaster broadcaster = new EmergencyNotificationBroadcaster(
                incidentMapper, messagingTemplate, matcher, providerOf(emergencyEventPublisher), txSupport);
        EmergencyIncidentLifecycleUseCase lifecycleUseCase = new EmergencyIncidentLifecycleUseCase(
                incidentRepo, incidentMapper, decisionEngine, alertClient, matcher, broadcaster, txSupport);
        EmergencyIncidentAnalyticsUseCase analyticsUseCase = new EmergencyIncidentAnalyticsUseCase(incidentRepo);
        return new EmergencyIncidentServiceImpl(lifecycleUseCase, analyticsUseCase);
    }

    public static BlackboxServiceImpl assembleBlackboxService(
            BlackboxEntryRepository blackboxRepo,
            BlackboxEntryMapper blackboxMapper,
            SimpMessagingTemplate messagingTemplate,
            EmergencyIncidentRepository incidentRepo,
            TelemetryClientService telemetryClient) {
        EmergencyTransactionSupport txSupport = new EmergencyTransactionSupport(providerOf(null));
        BlackboxRecordingUseCase useCase = new BlackboxRecordingUseCase(
                blackboxRepo, blackboxMapper, messagingTemplate, txSupport,
                providerOf(incidentRepo), providerOf(telemetryClient));
        return new BlackboxServiceImpl(useCase);
    }

    public static TelemetryEmergencyDetectorConsumer assembleTelemetryDetector(
            EmergencyIncidentService incidentService,
            AdsbFeedReader adsbFeedReader) {
        RedisEmergencyDetectorStateStore stateStore = new RedisEmergencyDetectorStateStore(
                providerOf(null), providerOf(null));
        TelemetryAnomalyDetectionUseCase useCase = new TelemetryAnomalyDetectionUseCase(
                incidentService, providerOf(adsbFeedReader), stateStore, new TelemetryAnomalyDetector());
        return new TelemetryEmergencyDetectorConsumer(useCase);
    }

    public static FlightLifecycleConsumer assembleFlightLifecycleConsumer(
            EmergencyIncidentRepository incidentRepo,
            EmergencyIncidentMapper incidentMapper,
            SimpMessagingTemplate messagingTemplate,
            DecisionEngineService decisionEngine,
            AlertClientService alertClient,
            EmergencyEventPublisher publisher,
            TransactionTemplate transactionTemplate) {
        return new FlightLifecycleConsumer(
                incidentRepo, incidentMapper, messagingTemplate, decisionEngine, alertClient,
                providerOf(publisher), providerOf(transactionTemplate));
    }

    public static EmergencyPendingActionRepository inMemoryPendingActionRepository() {
        Map<String, EmergencyPendingAction> byIncident = new LinkedHashMap<>();
        return (EmergencyPendingActionRepository) Proxy.newProxyInstance(
                EmergencyPendingActionRepository.class.getClassLoader(),
                new Class<?>[]{EmergencyPendingActionRepository.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        EmergencyPendingAction entity = (EmergencyPendingAction) args[0];
                        if (entity.getId() == null) entity.setId(UUID.randomUUID().toString());
                        byIncident.put(entity.getIncidentId(), entity);
                        yield entity;
                    }
                    case "findByIncidentId" -> Optional.ofNullable(byIncident.get((String) args[0]));
                    case "findByStatusOrderByTimeoutAtAsc" -> {
                        PendingActionStatus status = (PendingActionStatus) args[0];
                        yield byIncident.values().stream()
                                .filter(p -> p.getStatus() == status)
                                .sorted(Comparator.comparing(EmergencyPendingAction::getTimeoutAt))
                                .toList();
                    }
                    case "findByDroneIdAndStatus" -> {
                        String droneId = (String) args[0];
                        PendingActionStatus status = (PendingActionStatus) args[1];
                        yield byIncident.values().stream()
                                .filter(p -> droneId.equals(p.getDroneId()) && p.getStatus() == status)
                                .toList();
                    }
                    case "deleteByIncidentId" -> {
                        byIncident.remove((String) args[0]);
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException("Unsupported in test proxy: " + method.getName());
                });
    }

    public static <T> ObjectProvider<T> providerOf(T instance) {
        return new ObjectProvider<>() {
            @Override
            public T getObject(Object... args) throws BeansException {
                return instance;
            }

            @Override
            public T getIfAvailable() throws BeansException {
                return instance;
            }

            @Override
            public T getIfUnique() throws BeansException {
                return instance;
            }

            @Override
            public T getObject() throws BeansException {
                return instance;
            }
        };
    }
}
