package com.utm.simulation.simulation.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.simulation.simulation.domain.engine.CorridorRejoinPlanner;
import com.utm.simulation.simulation.domain.engine.EmergencyScenarioInjector;
import com.utm.simulation.simulation.domain.engine.SimulationStateMachine;
import com.utm.simulation.simulation.domain.engine.TrajectoryRoutePlanner;
import com.utm.simulation.simulation.domain.engine.UavKinematicsEngine;
import com.utm.simulation.simulation.infrastructure.client.ConnectivityClientService;
import com.utm.simulation.simulation.infrastructure.client.FlightClientService;
import com.utm.simulation.simulation.infrastructure.client.MissionClientService;
import com.utm.simulation.simulation.infrastructure.client.TelemetryClientService;
import com.utm.simulation.simulation.infrastructure.external.ExternalTakeoverDetector;
import com.utm.simulation.simulation.infrastructure.kafka.SimulationCommandAckPublisher;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationMapper;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationEventRepository;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import com.utm.simulation.simulation.infrastructure.telemetry.TelemetryBatchFlusher;

import java.time.Clock;

final class SimulationServiceTestAssembler {

    private SimulationServiceTestAssembler() {
    }

    static SimulationServiceImpl assemble(
            SimulationSessionRepository sessionRepository,
            SimulationEventRepository eventRepository,
            SimulationMapper simulationMapper,
            TelemetryClientService telemetryClientService,
            FlightClientService flightClientService,
            ConnectivityClientService connectivityClientService,
            MissionClientService missionClientService,
            SimulationCommandAckPublisher commandAckPublisher,
            ObjectMapper objectMapper,
            Clock clock,
            long externalTakeoverCheckIntervalMs) {
        UavKinematicsEngine kinematicsEngine = new UavKinematicsEngine();
        EmergencyScenarioInjector scenarioInjector = new EmergencyScenarioInjector();
        SimulationStateMachine stateMachine = new SimulationStateMachine();
        TrajectoryRoutePlanner routePlanner = new TrajectoryRoutePlanner();
        CorridorRejoinPlanner rejoinPlanner = new CorridorRejoinPlanner(routePlanner);

        TelemetryBatchFlusher batchFlusher = new TelemetryBatchFlusher(telemetryClientService);
        ExternalTakeoverDetector takeoverDetector = new ExternalTakeoverDetector(
                connectivityClientService, telemetryClientService, clock);
        SimulationRuntimeRegistry runtimeRegistry = new SimulationRuntimeRegistry(batchFlusher);
        SimulationStatePersistenceService persistenceService = new SimulationStatePersistenceService(
                sessionRepository, eventRepository, simulationMapper, runtimeRegistry, null, null, 1_000L);
        SimulationWaypointResolver waypointResolver = new SimulationWaypointResolver();
        SimulationCommandParser commandParser = new SimulationCommandParser(objectMapper);

        SimulationTickFailsafeHandler failsafeHandler = new SimulationTickFailsafeHandler(
                scenarioInjector, routePlanner, kinematicsEngine);
        SimulationTickStepProcessor stepProcessor = new SimulationTickStepProcessor(
                runtimeRegistry, kinematicsEngine, scenarioInjector, routePlanner, failsafeHandler);
        SimulationTickSideEffectPublisher sideEffectPublisher = new SimulationTickSideEffectPublisher(
                persistenceService, batchFlusher, flightClientService, commandAckPublisher);
        SimulationTickCoordinator tickCoordinator = new SimulationTickCoordinator(
                runtimeRegistry, persistenceService, takeoverDetector,
                stepProcessor, sideEffectPublisher, externalTakeoverCheckIntervalMs);

        SimulationSessionFactory sessionFactory = new SimulationSessionFactory(
                sessionRepository, simulationMapper, flightClientService, missionClientService,
                takeoverDetector, runtimeRegistry, persistenceService, waypointResolver,
                kinematicsEngine, stateMachine);
        SimulationBootstrapUseCase bootstrapUseCase = new SimulationBootstrapUseCase(
                sessionRepository, flightClientService, takeoverDetector, runtimeRegistry,
                persistenceService, waypointResolver, kinematicsEngine, stateMachine);
        SimulationLifecycleUseCase lifecycleUseCase = new SimulationLifecycleUseCase(
                sessionRepository, eventRepository, simulationMapper, flightClientService,
                runtimeRegistry, persistenceService, sessionFactory, bootstrapUseCase,
                tickCoordinator, stateMachine);
        SimulationScenarioUseCase scenarioUseCase = new SimulationScenarioUseCase(
                sessionRepository, simulationMapper, runtimeRegistry, persistenceService,
                stateMachine, scenarioInjector);
        SimulationQueryUseCase queryUseCase = new SimulationQueryUseCase(
                sessionRepository, eventRepository, simulationMapper, persistenceService, scenarioInjector);

        SimulationNavigationCommandExecutor navigationExecutor = new SimulationNavigationCommandExecutor(
                commandParser, routePlanner, rejoinPlanner);
        SimulationManeuverExecutor maneuverExecutor = new SimulationManeuverExecutor(
                commandParser, rejoinPlanner, navigationExecutor);
        SimulationCommandHandler commandHandler = new SimulationCommandHandler(
                runtimeRegistry, bootstrapUseCase, tickCoordinator, persistenceService,
                commandParser, maneuverExecutor, commandAckPublisher, stateMachine);

        return new SimulationServiceImpl(
                lifecycleUseCase, scenarioUseCase, queryUseCase, tickCoordinator, commandHandler);
    }
}
