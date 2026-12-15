package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.MissionProfileVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightAbortVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.application.FlightRouteAndTelemetrySupport.TelemetryCompletionSnapshot;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.TakeoffActivationGate;
import com.utm.flightops.flight.domain.engine.TakeoffActivationGate.FallbackEnergyCheck;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.api.MissionLookupSpi;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import com.utm.flightops.flight.infrastructure.redis.WeatherFeedReader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@Slf4j
public class FlightExecutionUseCase implements FlightLandingExecutor {

    private final FlightRepository flightRepository;
    private final FlightMapper flightMapper;
    private final DroneClientService droneClientService;
    private final HubClientService hubClientService;
    private final FlightStateMachine stateMachine;
    private final TakeoffActivationGate activationGate;
    private final ObjectProvider<AirspaceClientService> airspaceClientProvider;
    private final ObjectProvider<TelemetryClientService> telemetryClientProvider;
    private final ObjectProvider<WeatherFeedReader> weatherFeedReaderProvider;
    private final ObjectProvider<MissionLookupSpi> missionLookupProvider;
    private final ObjectProvider<LocalTrajectory4DChecker> trajectory4DCheckerProvider;
    private final ObjectProvider<EnergyModelService> energyModelServiceProvider;
    private final ObjectProvider<FlightEventPublisher> eventPublisherProvider;
    private final ObjectProvider<ConformanceStateStore> conformanceStateStoreProvider;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;
    private final double departureGpsMaxDistanceM;

    public FlightExecutionUseCase(
            FlightRepository flightRepository,
            FlightMapper flightMapper,
            DroneClientService droneClientService,
            HubClientService hubClientService,
            FlightStateMachine stateMachine,
            TakeoffActivationGate activationGate,
            ObjectProvider<AirspaceClientService> airspaceClientProvider,
            ObjectProvider<TelemetryClientService> telemetryClientProvider,
            ObjectProvider<WeatherFeedReader> weatherFeedReaderProvider,
            ObjectProvider<MissionLookupSpi> missionLookupProvider,
            ObjectProvider<LocalTrajectory4DChecker> trajectory4DCheckerProvider,
            ObjectProvider<EnergyModelService> energyModelServiceProvider,
            ObjectProvider<FlightEventPublisher> eventPublisherProvider,
            ObjectProvider<ConformanceStateStore> conformanceStateStoreProvider,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider,
            @Value("${utm.flight.departure-gps-max-distance-m:150.0}") double departureGpsMaxDistanceM) {
        this.flightRepository = flightRepository;
        this.flightMapper = flightMapper;
        this.droneClientService = droneClientService;
        this.hubClientService = hubClientService;
        this.stateMachine = stateMachine;
        this.activationGate = activationGate;
        this.airspaceClientProvider = airspaceClientProvider;
        this.telemetryClientProvider = telemetryClientProvider;
        this.weatherFeedReaderProvider = weatherFeedReaderProvider;
        this.missionLookupProvider = missionLookupProvider;
        this.trajectory4DCheckerProvider = trajectory4DCheckerProvider;
        this.energyModelServiceProvider = energyModelServiceProvider;
        this.eventPublisherProvider = eventPublisherProvider;
        this.conformanceStateStoreProvider = conformanceStateStoreProvider;
        this.transactionTemplateProvider = transactionTemplateProvider;
        this.departureGpsMaxDistanceM = Math.max(10.0, departureGpsMaxDistanceM);
    }

    public FlightVm startFlight(String id) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canStart(flight.getStatus(), flight.getAuthorizationStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Flight must be in AUTHORIZED status and APPROVED by ATC before takeoff");
        }
        if (flight.getSailLevel() == SailLevel.CERTIFIED) {
            throw new BadRequestException(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED,
                    "finalGrc", flight.getFinalGrc() != null ? String.valueOf(flight.getFinalGrc()) : "8+");
        }
        ZonedDateTime now = ZonedDateTime.now();
        if (activationGate.isAuthorizationExpired(flight.getActivationDeadline(), now)) {
            throw new BadRequestException(MessageCode.FLIGHT_AUTHORIZATION_EXPIRED,
                    "activationDeadline", flight.getActivationDeadline().toString());
        }

        boolean hasOverride = flight.getFeasibilityOverride() != null && !flight.getFeasibilityOverride().isBlank();
        TelemetryClientService telemetryClient = resolve(telemetryClientProvider);
        FlightTakeoffValidator.StartPreflightContext preflight = FlightTakeoffValidator.gatherAndValidateStartPreflight(
                flight, now, hasOverride, activationGate,
                resolve(airspaceClientProvider), resolve(trajectory4DCheckerProvider),
                resolve(weatherFeedReaderProvider), resolve(missionLookupProvider),
                droneClientService, telemetryClient);

        FlightTakeoffValidator.validatePrerequisiteAndTurnaround(flightRepository, activationGate, flight);
        if (preflight.droneOpt().isPresent()) {
            FlightTakeoffValidator.validateDroneReadyForTakeoff(
                    flightRepository, activationGate, resolve(energyModelServiceProvider),
                    flight, preflight.droneOpt().get(), preflight.liveWeather(), hasOverride);
        }
        FlightTakeoffValidator.validateExternalDroneAtDepartureHub(
                hubClientService, activationGate, departureGpsMaxDistanceM,
                flight, preflight.latestDroneTelOpt(), telemetryClient);

        FlightEventPublisher publisher = resolve(eventPublisherProvider);
        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    if (!stateMachine.canStart(target.getStatus(), target.getAuthorizationStatus())) {
                        throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                                "Flight must be in AUTHORIZED status and APPROVED by ATC before takeoff");
                    }
                    target.setStatus(FlightStatus.ACTIVE);
                    target.setOperationalIntentState(OperationalIntentState.ACTIVATED);
                    ZonedDateTime activationTime = ZonedDateTime.now();
                    target.setActualDeparture(activationTime);
                    target.setActivationConfirmedAt(activationTime);
                    try {
                        target.setActivationConfirmedBy(AuthenticationUtils.extractUserId());
                    } catch (Exception ignored) {
                        target.setActivationConfirmedBy("PILOT");
                    }
                    Flight persisted = flightRepository.saveAndFlush(target);
                    FlightApplicationSupport.publishEvent(publisher, FlightLifecycleEvent.FLIGHT_STARTED, persisted, null, null, null);
                    return persisted;
                });
        log.info("Flight ID: {} started (active)", id);
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm completeFlight(String id, String landingHubId) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canComplete(flight.getStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE, "Only active flights can be completed");
        }
        String trimmedLandingHub = (landingHubId != null && !landingHubId.isBlank()) ? landingHubId.trim() : null;
        TelemetryCompletionSnapshot snapshot = FlightRouteAndTelemetrySupport.fetchTelemetryCompletionSnapshot(
                resolve(telemetryClientProvider), flight);
        FlightEventPublisher publisher = resolve(eventPublisherProvider);

        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    if (!stateMachine.canComplete(target.getStatus())) {
                        throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE, "Only active flights can be completed");
                    }
                    FlightRouteAndTelemetrySupport.applyTelemetrySnapshot(target, snapshot);
                    target.setStatus(FlightStatus.COMPLETED);
                    target.setOperationalIntentState(OperationalIntentState.ENDED);
                    target.setActualArrival(ZonedDateTime.now());
                    if (trimmedLandingHub != null && Objects.equals(trimmedLandingHub, target.getDepartureHubId())
                            && !Objects.equals(trimmedLandingHub, target.getArrivalHubId())) {
                        target.setNotes((target.getNotes() != null ? target.getNotes() + "\n" : "")
                                + "Completed return-to-home landing at departure hub");
                    }
                    Flight persisted = flightRepository.saveAndFlush(target);
                    String effectiveHub = trimmedLandingHub != null ? trimmedLandingHub : persisted.getArrivalHubId();
                    FlightApplicationSupport.publishEvent(publisher, FlightLifecycleEvent.FLIGHT_COMPLETED, persisted, effectiveHub, null, null);
                    FlightApplicationSupport.publishConformanceResolved(publisher, persisted, "Flight completed at hub " + effectiveHub);
                    return persisted;
                });
        ConformanceStateStore stateStore = resolve(conformanceStateStoreProvider);
        if (stateStore != null) {
            stateStore.clearContingencyCorridor(id);
        }
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm abortFlight(String id, FlightAbortVm abortVm) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canAbort(flight.getStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Cannot abort a completed, cancelled, or already emergency landing flight");
        }
        TelemetryCompletionSnapshot snapshot = stateMachine.isAirborne(flight.getStatus())
                ? FlightRouteAndTelemetrySupport.fetchTelemetryCompletionSnapshot(resolve(telemetryClientProvider), flight)
                : new TelemetryCompletionSnapshot(null, null);
        String trimmedReason = (abortVm != null && abortVm.reason() != null && !abortVm.reason().isBlank())
                ? abortVm.reason().trim()
                : null;
        FlightEventPublisher publisher = resolve(eventPublisherProvider);

        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    if (!stateMachine.canAbort(target.getStatus())) {
                        throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                                "Cannot abort a completed, cancelled, or already emergency landing flight");
                    }
                    if (stateMachine.isAirborne(target.getStatus())) {
                        FlightRouteAndTelemetrySupport.applyTelemetrySnapshot(target, snapshot);
                        target.setStatus(FlightStatus.EMERGENCY_LANDING);
                        target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
                        target.setActualArrival(ZonedDateTime.now());
                    } else {
                        target.setStatus(FlightStatus.CANCELLED);
                        target.setOperationalIntentState(OperationalIntentState.ENDED);
                    }
                    if (trimmedReason != null) {
                        target.setNotes((target.getNotes() != null ? target.getNotes() + "\n" : "")
                                + "Aborted reason: " + trimmedReason);
                    }
                    Flight persisted = flightRepository.saveAndFlush(target);
                    String eventType = persisted.getStatus() == FlightStatus.EMERGENCY_LANDING
                            ? FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING
                            : FlightLifecycleEvent.FLIGHT_CANCELLED;
                    FlightApplicationSupport.publishEvent(publisher, eventType, persisted, null, null, trimmedReason);
                    FlightApplicationSupport.publishConformanceResolved(
                            publisher, persisted, "Flight terminated (" + persisted.getStatus().getValue() + ")");
                    return persisted;
                });
        ConformanceStateStore stateStore = resolve(conformanceStateStoreProvider);
        if (stateStore != null) {
            stateStore.clearContingencyCorridor(id);
        }
        log.warn("Flight ID: {} was aborted / cancelled (status: {})", id, savedFlight.getStatus());
        return flightMapper.toVm(savedFlight);
    }

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
