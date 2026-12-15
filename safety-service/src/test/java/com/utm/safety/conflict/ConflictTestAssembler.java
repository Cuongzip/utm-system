package com.utm.safety.conflict;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.conflict.application.ActiveFlightSnapshotProvider;
import com.utm.safety.conflict.application.AirspaceBreachUseCase;
import com.utm.safety.conflict.application.ConflictAdviceUseCase;
import com.utm.safety.conflict.application.ConflictAutoResumeCoordinator;
import com.utm.safety.conflict.application.ConflictDetectionService;
import com.utm.safety.conflict.application.ConflictDetectionServiceImpl;
import com.utm.safety.conflict.application.ConflictDomainAdapter;
import com.utm.safety.conflict.application.ConflictLifecycleUseCase;
import com.utm.safety.conflict.application.ConflictResolutionUseCase;
import com.utm.safety.conflict.application.ConflictScanUseCase;
import com.utm.safety.conflict.application.ConflictServiceImpl;
import com.utm.safety.conflict.application.ConflictSnapshotService;
import com.utm.safety.conflict.application.LiveConflictEvaluationUseCase;
import com.utm.safety.conflict.application.PairConflictPersistenceHandler;
import com.utm.safety.conflict.application.PairConflictResolutionHandler;
import com.utm.safety.conflict.application.PairConflictSideEffectDispatcher;
import com.utm.safety.conflict.application.StrategicTrajectoryUseCase;
import com.utm.safety.conflict.domain.policy.AcasVerticalCoordinator;
import com.utm.safety.conflict.domain.policy.AirspaceBreachClassifier;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.conflict.infrastructure.client.ConflictAirspaceClient;
import com.utm.safety.conflict.infrastructure.client.ConflictAirspaceClientImpl;
import com.utm.safety.conflict.infrastructure.client.ConflictDroneCommandClient;
import com.utm.safety.conflict.infrastructure.client.ConflictDroneCommandClientImpl;
import com.utm.safety.conflict.infrastructure.client.ConflictFlightClient;
import com.utm.safety.conflict.infrastructure.client.ConflictFlightClientImpl;
import com.utm.safety.conflict.infrastructure.client.ConflictLlmAdviceClient;
import com.utm.safety.conflict.infrastructure.client.ConflictLlmAdviceClientImpl;
import com.utm.safety.conflict.infrastructure.client.ConflictTelemetryClient;
import com.utm.safety.conflict.infrastructure.client.ConflictTelemetryClientImpl;
import com.utm.safety.conflict.infrastructure.client.ConflictUpstreamDegradationTracker;
import com.utm.safety.conflict.infrastructure.config.ConflictServiceUrlConfig;
import com.utm.safety.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.safety.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.safety.conflict.infrastructure.mapper.ConflictMapper;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import com.utm.safety.conflict.infrastructure.redis.RedisConflictStateStore;
import com.utm.safety.emergency.api.EmergencyCommandPort;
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
            ConflictServiceUrlConfig serviceUrlConfig,
            ConflictDetectionMapper conflictDetectionMapper,
            AlertCommandPort alertCommandPort,
            EmergencyCommandPort emergencyCommandPort) {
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
        ConflictDroneCommandClient droneCommandClient = new ConflictDroneCommandClientImpl(restClient, serviceUrlConfig, tracker);

        ActiveFlightSnapshotProvider snapshotProvider = new ActiveFlightSnapshotProvider(flightClient, clock);
        AirspaceBreachUseCase airspaceBreachUseCase = new AirspaceBreachUseCase(
                conflictRepository, conflictSnapshotService, conflictDetectionMapper,
                airspaceClient, alertCommandPort, stateStore, domainAdapter,
                breachClassifier, resolutionRuleAdvisor, providerOf(null));
        PairConflictSideEffectDispatcher sideEffectDispatcher = new PairConflictSideEffectDispatcher(
                droneCommandClient, alertCommandPort, emergencyCommandPort, domainAdapter, resolutionRuleAdvisor);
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
                conflictRepository, conflictDetectionMapper, telemetryClient, alertCommandPort,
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
            ConflictServiceUrlConfig serviceUrlConfig,
            LlmReasoningClient llmReasoningClient,
            ConflictDetectionService conflictDetectionService) {
        return assembleConflictService(
                conflictRepository, conflictMapper, objectMapper, restClient, serviceUrlConfig,
                llmReasoningClient, conflictDetectionService, null, null);
    }

    public static ConflictServiceImpl assembleConflictService(
            ConflictRepository conflictRepository,
            ConflictMapper conflictMapper,
            ObjectMapper objectMapper,
            RestClient restClient,
            ConflictServiceUrlConfig serviceUrlConfig,
            LlmReasoningClient llmReasoningClient,
            ConflictDetectionService conflictDetectionService,
            AlertCommandPort alertCommandPort,
            EmergencyCommandPort emergencyCommandPort) {
        SeraPriorityPolicy seraPolicy = new SeraPriorityPolicy();
        LiveSeparationEvaluator separationEvaluator = new LiveSeparationEvaluator(new Trajectory4DEngine(), seraPolicy);
        ResolutionRuleAdvisor resolutionRuleAdvisor = new ResolutionRuleAdvisor(separationEvaluator);
        ConflictDomainAdapter domainAdapter = new ConflictDomainAdapter();

        boolean hasHttp = restClient != null && serviceUrlConfig != null;
        ConflictUpstreamDegradationTracker tracker = ConflictUpstreamDegradationTracker.noop();
        ConflictFlightClient flightClient = hasHttp ? new ConflictFlightClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictTelemetryClient telemetryClient = hasHttp ? new ConflictTelemetryClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictAirspaceClient airspaceClient = hasHttp ? new ConflictAirspaceClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictDroneCommandClient droneCommandClient = hasHttp ? new ConflictDroneCommandClientImpl(restClient, serviceUrlConfig, tracker) : null;
        ConflictLlmAdviceClient llmAdviceClient = new ConflictLlmAdviceClientImpl(providerOf(llmReasoningClient));

        ConflictAutoResumeCoordinator autoResumeCoordinator = new ConflictAutoResumeCoordinator(
                flightClient, telemetryClient, droneCommandClient, domainAdapter,
                separationEvaluator, resolutionRuleAdvisor, objectMapper);
        ConflictLifecycleUseCase lifecycleUseCase = new ConflictLifecycleUseCase(
                conflictRepository, conflictMapper, flightClient, alertCommandPort,
                resolutionRuleAdvisor, providerOf(conflictDetectionService));
        ConflictResolutionUseCase resolutionUseCase = new ConflictResolutionUseCase(
                conflictRepository, conflictMapper, alertCommandPort, emergencyCommandPort,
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
