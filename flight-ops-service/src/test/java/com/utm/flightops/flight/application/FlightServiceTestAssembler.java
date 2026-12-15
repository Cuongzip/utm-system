package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.flight.FlightAbortVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator;
import com.utm.flightops.flight.domain.engine.ConformanceHysteresisPolicy;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.HubRouteAnchoringEngine;
import com.utm.flightops.flight.domain.engine.RouteGeometryCompiler;
import com.utm.flightops.flight.domain.engine.TakeoffActivationGate;
import com.utm.flightops.flight.api.MissionLookupSpi;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.config.OptionalBeanProvider;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.mapper.FeasibilityMapper;
import com.utm.flightops.flight.infrastructure.mapper.FlightConformanceMapper;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.repository.FeasibilityEvaluationRepository;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import com.utm.flightops.flight.infrastructure.redis.RedisConformanceStateStore;
import com.utm.flightops.flight.infrastructure.redis.WeatherFeedReader;

final class FlightServiceTestAssembler {

    private FlightServiceTestAssembler() {
    }

    static FlightBuilder flightBuilder(
            FlightRepository flightRepository,
            FlightMapper flightMapper,
            DroneClientService droneClientService,
            HubClientService hubClientService) {
        return new FlightBuilder(flightRepository, flightMapper, droneClientService, hubClientService);
    }

    static ConformanceBuilder conformanceBuilder(
            FlightRepository flightRepository,
            FlightConformanceRepository conformanceRepository,
            TelemetryClientService telemetryClientService,
            FlightConformanceMapper conformanceMapper) {
        return new ConformanceBuilder(flightRepository, conformanceRepository, telemetryClientService, conformanceMapper);
    }

    static FeasibilityServiceImpl feasibilityService(
            FlightRepository flightRepository,
            FeasibilityEvaluationRepository evaluationRepository,
            EnergyModelService energyModelService,
            DroneClientService droneClientService,
            FeasibilityMapper feasibilityMapper,
            FlightMapper flightMapper,
            AirspaceClientService airspaceClientService,
            LocalTrajectory4DChecker trajectory4DChecker,
            WeatherFeedReader weatherFeedReader,
            MissionLookupSpi missionLookupSpi,
            FlightEventPublisher eventPublisher,
            SoraAssessmentService soraService) {
        FeasibilityEvaluationUseCase evalUseCase = new FeasibilityEvaluationUseCase(
                flightRepository,
                evaluationRepository,
                energyModelService,
                droneClientService,
                feasibilityMapper,
                OptionalBeanProvider.of(weatherFeedReader),
                OptionalBeanProvider.of(missionLookupSpi),
                OptionalBeanProvider.empty(),
                OptionalBeanProvider.empty());
        FeasibilityOverrideUseCase overrideUseCase = new FeasibilityOverrideUseCase(
                flightRepository,
                flightMapper,
                droneClientService,
                new FlightStateMachine(),
                OptionalBeanProvider.of(eventPublisher),
                OptionalBeanProvider.of(airspaceClientService),
                OptionalBeanProvider.of(trajectory4DChecker),
                OptionalBeanProvider.of(soraService),
                OptionalBeanProvider.empty());
        return new FeasibilityServiceImpl(evalUseCase, overrideUseCase);
    }

    static final class FlightBuilder {
        private final FlightRepository flightRepository;
        private final FlightMapper flightMapper;
        private final DroneClientService droneClientService;
        private final HubClientService hubClientService;
        private AirspaceClientService airspaceClient;
        private TelemetryClientService telemetryClient;
        private WeatherFeedReader weatherFeedReader;
        private FeasibilityService feasibilityService;
        private FlightEventPublisher eventPublisher;
        private MissionLookupSpi missionLookup;
        private LocalTrajectory4DChecker trajectoryChecker;
        private SoraAssessmentService soraService;
        private ConformanceStateStore conformanceStateStore;
        private EnergyModelService energyModelService;
        private double departureGpsMaxDistanceM = 150.0;
        private long contingencyTransitionGraceSec = 15L;

        private FlightBuilder(
                FlightRepository flightRepository,
                FlightMapper flightMapper,
                DroneClientService droneClientService,
                HubClientService hubClientService) {
            this.flightRepository = flightRepository;
            this.flightMapper = flightMapper;
            this.droneClientService = droneClientService;
            this.hubClientService = hubClientService;
        }

        FlightBuilder airspaceClient(AirspaceClientService v) { this.airspaceClient = v; return this; }
        FlightBuilder telemetryClient(TelemetryClientService v) { this.telemetryClient = v; return this; }
        FlightBuilder weatherFeedReader(WeatherFeedReader v) { this.weatherFeedReader = v; return this; }
        FlightBuilder feasibilityService(FeasibilityService v) { this.feasibilityService = v; return this; }
        FlightBuilder eventPublisher(FlightEventPublisher v) { this.eventPublisher = v; return this; }
        FlightBuilder missionLookup(MissionLookupSpi v) { this.missionLookup = v; return this; }
        FlightBuilder trajectoryChecker(LocalTrajectory4DChecker v) { this.trajectoryChecker = v; return this; }
        FlightBuilder soraService(SoraAssessmentService v) { this.soraService = v; return this; }
        FlightBuilder conformanceStateStore(ConformanceStateStore v) { this.conformanceStateStore = v; return this; }
        FlightBuilder energyModelService(EnergyModelService v) { this.energyModelService = v; return this; }
        FlightBuilder departureGpsMaxDistanceM(double v) { this.departureGpsMaxDistanceM = v; return this; }
        FlightBuilder contingencyTransitionGraceSec(long v) { this.contingencyTransitionGraceSec = v; return this; }

        FlightServiceImpl build() {
            FlightStateMachine stateMachine = new FlightStateMachine();
            TakeoffActivationGate activationGate = new TakeoffActivationGate();
            HubRouteAnchoringEngine anchoringEngine = new HubRouteAnchoringEngine();
            FlightContingencyCalculator contingencyCalculator = new FlightContingencyCalculator();

            FlightQueryUseCase queryUseCase = new FlightQueryUseCase(flightRepository, flightMapper);
            FlightCrudUseCase crudUseCase = new FlightCrudUseCase(
                    flightRepository, flightMapper, droneClientService, hubClientService,
                    stateMachine, anchoringEngine,
                    OptionalBeanProvider.of(feasibilityService),
                    OptionalBeanProvider.of(eventPublisher),
                    OptionalBeanProvider.of(soraService),
                    OptionalBeanProvider.empty());
            FlightAuthorizationUseCase authUseCase = new FlightAuthorizationUseCase(
                    flightRepository, flightMapper, droneClientService, hubClientService, stateMachine,
                    OptionalBeanProvider.of(airspaceClient),
                    OptionalBeanProvider.of(weatherFeedReader),
                    OptionalBeanProvider.of(trajectoryChecker),
                    OptionalBeanProvider.of(soraService),
                    OptionalBeanProvider.of(eventPublisher),
                    OptionalBeanProvider.empty());
            FlightExecutionUseCase executionUseCase = new FlightExecutionUseCase(
                    flightRepository, flightMapper, droneClientService, hubClientService,
                    stateMachine, activationGate,
                    OptionalBeanProvider.of(airspaceClient),
                    OptionalBeanProvider.of(telemetryClient),
                    OptionalBeanProvider.of(weatherFeedReader),
                    OptionalBeanProvider.of(missionLookup),
                    OptionalBeanProvider.of(trajectoryChecker),
                    OptionalBeanProvider.of(energyModelService),
                    OptionalBeanProvider.of(eventPublisher),
                    OptionalBeanProvider.of(conformanceStateStore),
                    OptionalBeanProvider.empty(),
                    departureGpsMaxDistanceM);
            FlightContingencySupport contingencySupport = new FlightContingencySupport(
                    flightRepository, droneClientService, hubClientService, stateMachine, contingencyCalculator,
                    OptionalBeanProvider.of(airspaceClient),
                    OptionalBeanProvider.of(telemetryClient),
                    OptionalBeanProvider.of(weatherFeedReader),
                    OptionalBeanProvider.of(trajectoryChecker),
                    OptionalBeanProvider.of(energyModelService),
                    OptionalBeanProvider.of(eventPublisher),
                    OptionalBeanProvider.of(conformanceStateStore),
                    OptionalBeanProvider.empty(),
                    contingencyTransitionGraceSec);
            FlightContingencyUseCase contingencyUseCase = new FlightContingencyUseCase(
                    flightRepository, flightMapper, stateMachine, contingencyCalculator, contingencySupport);
            FlightTacticalControlUseCase tacticalUseCase = new FlightTacticalControlUseCase(
                    flightRepository, flightMapper, hubClientService, stateMachine, anchoringEngine, contingencyCalculator,
                    OptionalBeanProvider.of(telemetryClient),
                    OptionalBeanProvider.of(eventPublisher),
                    OptionalBeanProvider.of(conformanceStateStore),
                    OptionalBeanProvider.empty(),
                    contingencyTransitionGraceSec);

            return new FlightServiceImpl(
                    queryUseCase, crudUseCase, authUseCase, executionUseCase,
                    contingencyUseCase, tacticalUseCase, OptionalBeanProvider.of(soraService));
        }
    }

    static final class ConformanceBuilder {
        private final FlightRepository flightRepository;
        private final FlightConformanceRepository conformanceRepository;
        private final TelemetryClientService telemetryClientService;
        private final FlightConformanceMapper conformanceMapper;
        private FlightEventPublisher eventPublisher;
        private DroneClientService droneClient;
        private HubClientService hubClient;
        private FlightLandingExecutor landingExecutor;
        private ConformanceStateStore stateStore;
        private long warningTimeoutSec = 10L;
        private long contingentTimeoutSec = 25L;
        private double minSafeAltitudeM = 25.0;
        private long contingencyTransitionGraceSec = 15L;
        private long touchdownConfirmSec = 4L;

        private ConformanceBuilder(
                FlightRepository flightRepository,
                FlightConformanceRepository conformanceRepository,
                TelemetryClientService telemetryClientService,
                FlightConformanceMapper conformanceMapper) {
            this.flightRepository = flightRepository;
            this.conformanceRepository = conformanceRepository;
            this.telemetryClientService = telemetryClientService;
            this.conformanceMapper = conformanceMapper;
        }

        ConformanceBuilder eventPublisher(FlightEventPublisher v) { this.eventPublisher = v; return this; }
        ConformanceBuilder droneClient(DroneClientService v) { this.droneClient = v; return this; }
        ConformanceBuilder hubClient(HubClientService v) { this.hubClient = v; return this; }
        ConformanceBuilder stateStore(ConformanceStateStore v) { this.stateStore = v; return this; }
        ConformanceBuilder contingencyTransitionGraceSec(long v) { this.contingencyTransitionGraceSec = v; return this; }
        ConformanceBuilder touchdownConfirmSec(long v) { this.touchdownConfirmSec = v; return this; }

        ConformanceBuilder flightService(FlightService flightService) {
            if (flightService == null) {
                this.landingExecutor = null;
            } else {
                this.landingExecutor = new FlightLandingExecutor() {
                    @Override
                    public FlightVm completeFlight(String id, String landingHubId) {
                        return flightService.completeFlight(id, landingHubId);
                    }

                    @Override
                    public FlightVm abortFlight(String id, FlightAbortVm abortVm) {
                        return flightService.abortFlight(id, abortVm);
                    }
                };
            }
            return this;
        }

        FlightConformanceServiceImpl build() {
            ConformanceStateStore store = stateStore != null ? stateStore : RedisConformanceStateStore.inMemory();
            FlightStateMachine stateMachine = new FlightStateMachine();
            RouteGeometryCompiler routeCompiler = new RouteGeometryCompiler();
            ConformanceHysteresisPolicy hysteresisPolicy = new ConformanceHysteresisPolicy();
            ConformanceEnvelopeEvaluator envelopeEvaluator = new ConformanceEnvelopeEvaluator();
            ConformanceSlaCoordinator slaCoordinator = new ConformanceSlaCoordinator(
                    flightRepository, store, stateMachine, hysteresisPolicy);
            ConformanceTrackingHelper trackingHelper = new ConformanceTrackingHelper(
                    store, routeCompiler, envelopeEvaluator);
            ConformanceSampleEvaluator sampleEvaluator = new ConformanceSampleEvaluator(
                    conformanceRepository, conformanceMapper, store, envelopeEvaluator,
                    hysteresisPolicy, slaCoordinator, trackingHelper);
            ConformanceNotificationDispatcher dispatcher = new ConformanceNotificationDispatcher(
                    OptionalBeanProvider.of(eventPublisher),
                    OptionalBeanProvider.of(droneClient),
                    OptionalBeanProvider.of(hubClient),
                    OptionalBeanProvider.of(landingExecutor),
                    store,
                    envelopeEvaluator);
            ConformanceEvaluationUseCase useCase = new ConformanceEvaluationUseCase(
                    flightRepository, conformanceRepository, telemetryClientService, conformanceMapper,
                    store, sampleEvaluator, dispatcher, OptionalBeanProvider.empty(),
                    warningTimeoutSec, contingentTimeoutSec, minSafeAltitudeM,
                    contingencyTransitionGraceSec, touchdownConfirmSec);
            return new FlightConformanceServiceImpl(useCase);
        }
    }
}
