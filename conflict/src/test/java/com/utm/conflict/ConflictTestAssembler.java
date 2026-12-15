package com.utm.conflict;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.conflict.application.ActiveFlightSnapshotProvider;
import com.utm.conflict.application.AirspaceBreachUseCase;
import com.utm.conflict.application.ConflictAdviceUseCase;
import com.utm.conflict.application.ConflictAutoResumeCoordinator;
import com.utm.conflict.application.ConflictDetectionService;
import com.utm.conflict.application.ConflictDetectionServiceImpl;
import com.utm.conflict.application.ConflictDomainAdapter;
import com.utm.conflict.application.ConflictLifecycleUseCase;
import com.utm.conflict.application.ConflictResolutionUseCase;
import com.utm.conflict.application.ConflictScanUseCase;
import com.utm.conflict.application.ConflictServiceImpl;
import com.utm.conflict.application.ConflictSnapshotService;
import com.utm.conflict.application.LiveConflictEvaluationUseCase;
import com.utm.conflict.application.PairConflictPersistenceHandler;
import com.utm.conflict.application.PairConflictResolutionHandler;
import com.utm.conflict.application.PairConflictSideEffectDispatcher;
import com.utm.conflict.application.StrategicTrajectoryUseCase;
import com.utm.conflict.domain.policy.AcasVerticalCoordinator;
import com.utm.conflict.domain.policy.AirspaceBreachClassifier;
import com.utm.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.conflict.domain.policy.PairPersistencePolicy;
import com.utm.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.conflict.infrastructure.client.ConflictAirspaceClient;
import com.utm.conflict.infrastructure.client.ConflictAirspaceClientImpl;
import com.utm.conflict.infrastructure.client.ConflictAlertClient;
import com.utm.conflict.infrastructure.client.ConflictAlertClientImpl;
import com.utm.conflict.infrastructure.client.ConflictDroneCommandClient;
import com.utm.conflict.infrastructure.client.ConflictDroneCommandClientImpl;
import com.utm.conflict.infrastructure.client.ConflictEmergencyClient;
import com.utm.conflict.infrastructure.client.ConflictEmergencyClientImpl;
import com.utm.conflict.infrastructure.client.ConflictFlightClient;
import com.utm.conflict.infrastructure.client.ConflictFlightClientImpl;
import com.utm.conflict.infrastructure.client.ConflictLlmAdviceClient;
import com.utm.conflict.infrastructure.client.ConflictLlmAdviceClientImpl;
import com.utm.conflict.infrastructure.client.ConflictTelemetryClient;
import com.utm.conflict.infrastructure.client.ConflictTelemetryClientImpl;
import com.utm.conflict.infrastructure.client.ConflictUpstreamDegradationTracker;
import com.utm.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.conflict.infrastructure.config.ServiceUrlConfig;
import com.utm.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.conflict.infrastructure.mapper.ConflictMapper;
import com.utm.conflict.infrastructure.persistence.repository.ConflictRepository;
import com.utm.conflict.infrastructure.redis.RedisConflictStateStore;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.client.RestClient;

import java.time.Clock;

public final class ConflictTestAssembler {

    private ConflictTestAssembler() {
    }

    public record DetectionAssembly(
            ConflictDetectionServiceImpl service,
            RedisConflictStateStore stateStore,
            ConflictThresholdsProperties thresholdsProperties) {
    }

    public static DetectionAssembly assembleDetection(
            ConflictRepository conflictRepository,
            ConflictSnapshotService conflictSnapshotService,
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            ConflictDetectionMapper conflictDetectionMapper) {
        Clock clock = Clock.systemUTC();
        ConflictThresholdsProperties thresholds = new ConflictThresholdsProperties();
        SeraPriorityPolicy seraPolicy = new SeraPriorityPolicy();
        AcasVerticalCoordinator acasCoordinator = new AcasVerticalCoordinator();
        LiveSeparationEvaluator separationEvaluator = new LiveSeparationEvaluator(
                new Trajectory4DEngine(), seraPolicy, acasCoordinator);
        PairPersistencePolicy persistencePolicy = new PairPersistencePolicy();
        AirspaceBreachClassifier breachClassifier = new AirspaceBreachClassifier(separationEvaluator);
        ResolutionRuleAdvisor resolutionRuleAdvisor = new ResolutionRuleAdvisor(separationEvaluator);
        ConflictDomainAdapter domainAdapter = new ConflictDomainAdapter();
        RedisConflictStateStore stateStore = new RedisConflictStateStore(providerOf(null), providerOf(null), clock);

        ConflictUpstreamDegradationTracker tracker = ConflictUpstreamDegradationTracker.noop();
        ConflictFlightClient flightClient = new ConflictFlightClientImpl(restClient, serviceUrlConfig, tracker);
        ConflictTelemetryClient telemetryClient = new ConflictTelemetryClientImpl(restClient, serviceUrlConfig, tracker);
        ConflictAirspaceClient airspaceClient = new ConflictAirspaceClientImpl(restClient, serviceUrlConfig, tracker);
        ConflictAlertClient alertClient = new ConflictAlertClientImpl(restClient, serviceUrlConfig, tracker);
        ConflictEmergencyClient emergencyClient = new ConflictEmergencyClientImpl(restClient, serviceUrlConfig, tracker);
        ConflictDroneCommandClient droneCommandClient = new ConflictDroneCommandClientImpl(restClient, serviceUrlConfig, tracker);

        ActiveFlightSnapshotProvider snapshotProvider = new ActiveFlightSnapshotProvider(flightClient, clock);
        AirspaceBreachUseCase airspaceBreachUseCase = new AirspaceBreachUseCase(
                conflictRepository, conflictSnapshotService, conflictDetectionMapper,
                airspaceClient, alertClient, stateStore, domainAdapter,
                breachClassifier, resolutionRuleAdvisor, providerOf(null));
        PairConflictSideEffectDispatcher sideEffectDispatcher = new PairConflictSideEffectDispatcher(
                droneCommandClient, alertClient, emergencyClient, domainAdapter, resolutionRuleAdvisor);
        PairConflictResolutionHandler resolutionHandler = new PairConflictResolutionHandler(
                conflictRepository, conflictDetectionMapper, stateStore,
                separationEvaluator, persistencePolicy, sideEffectDispatcher, providerOf(null), clock);
        PairConflictPersistenceHandler persistenceHandler = new PairConflictPersistenceHandler(
                conflictRepository, conflictSnapshotService, conflictDetectionMapper, stateStore,
                domainAdapter, separationEvaluator, persistencePolicy, resolutionHandler, providerOf(null), clock);
        LiveConflictEvaluationUseCase liveUseCase = new LiveConflictEvaluationUseCase(
                conflictRepository, telemetryClient, snapshotProvider, airspaceBreachUseCase,
                persistenceHandler, resolutionHandler, sideEffectDispatcher, stateStore,
                domainAdapter, separationEvaluator, seraPolicy, thresholds, clock);
        ConflictScanUseCase scanUseCase = new ConflictScanUseCase(
                conflictRepository, conflictDetectionMapper, telemetryClient, alertClient,
                snapshotProvider, airspaceBreachUseCase, persistenceHandler, resolutionHandler,
                sideEffectDispatcher, stateStore, domainAdapter, separationEvaluator,
                seraPolicy, persistencePolicy, thresholds, clock);
        StrategicTrajectoryUseCase strategicUseCase = new StrategicTrajectoryUseCase(
                flightClient, domainAdapter, separationEvaluator, thresholds);

        return new DetectionAssembly(
                new ConflictDetectionServiceImpl(liveUseCase, scanUseCase, strategicUseCase),
                stateStore,
                thresholds);
    }

    public static ConflictServiceImpl assembleConflictService(
            ConflictRepository conflictRepository,
            ConflictMapper conflictMapper,
            ObjectMapper objectMapper,
            RestClient restClient,
            ServiceUrlConfig serviceUrlConfig,
            LlmReasoningClient llmReasoningClient,
            ConflictDetectionService conflictDetectionService) {
        SeraPriorityPolicy seraPolicy = new SeraPriorityPolicy();
        LiveSeparationEvaluator separationEvaluator = new LiveSeparationEvaluator(new Trajectory4DEngine(), seraPolicy);
        ResolutionRuleAdvisor resolutionRuleAdvisor = new ResolutionRuleAdvisor(separationEvaluator);
        ConflictDomainAdapter domainAdapter = new ConflictDomainAdapter();

        boolean hasHttp = restClient != null && serviceUrlConfig != null;
        ConflictUpstreamDegradationTracker tracker = ConflictUpstreamDegradationTracker.noop();
        ConflictFlightClient flightClient = hasHttp ? new ConflictFlightClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictTelemetryClient telemetryClient = hasHttp ? new ConflictTelemetryClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictAirspaceClient airspaceClient = hasHttp ? new ConflictAirspaceClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictAlertClient alertClient = hasHttp ? new ConflictAlertClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictEmergencyClient emergencyClient = hasHttp ? new ConflictEmergencyClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictDroneCommandClient droneCommandClient = hasHttp ? new ConflictDroneCommandClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictLlmAdviceClient llmAdviceClient = new ConflictLlmAdviceClientImpl(providerOf(llmReasoningClient));

        ConflictAutoResumeCoordinator autoResumeCoordinator = new ConflictAutoResumeCoordinator(
                flightClient, telemetryClient, droneCommandClient, domainAdapter,
                separationEvaluator, resolutionRuleAdvisor, objectMapper);
        ConflictLifecycleUseCase lifecycleUseCase = new ConflictLifecycleUseCase(
                conflictRepository, conflictMapper, flightClient, alertClient,
                resolutionRuleAdvisor, providerOf(conflictDetectionService));
        ConflictResolutionUseCase resolutionUseCase = new ConflictResolutionUseCase(
                conflictRepository, conflictMapper, alertClient, emergencyClient,
                autoResumeCoordinator, resolutionRuleAdvisor, providerOf(conflictDetectionService));
        ConflictAdviceUseCase adviceUseCase = new ConflictAdviceUseCase(
                conflictRepository, flightClient, telemetryClient, airspaceClient,
                llmAdviceClient, domainAdapter, seraPolicy, resolutionRuleAdvisor);

        return new ConflictServiceImpl(lifecycleUseCase, resolutionUseCase, adviceUseCase, autoResumeCoordinator);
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
