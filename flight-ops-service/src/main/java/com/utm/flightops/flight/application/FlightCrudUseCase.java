package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPutVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.HubRouteAnchoringEngine;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightWaypoint;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

@Service
@Slf4j
public class FlightCrudUseCase {

    private final FlightRepository flightRepository;
    private final FlightMapper flightMapper;
    private final DroneClientService droneClientService;
    private final HubClientService hubClientService;
    private final FlightStateMachine stateMachine;
    private final HubRouteAnchoringEngine anchoringEngine;
    private final ObjectProvider<FeasibilityService> feasibilityServiceProvider;
    private final ObjectProvider<FlightEventPublisher> eventPublisherProvider;
    private final ObjectProvider<SoraAssessmentService> soraServiceProvider;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;

    public FlightCrudUseCase(
            FlightRepository flightRepository,
            FlightMapper flightMapper,
            DroneClientService droneClientService,
            HubClientService hubClientService,
            FlightStateMachine stateMachine,
            HubRouteAnchoringEngine anchoringEngine,
            ObjectProvider<FeasibilityService> feasibilityServiceProvider,
            ObjectProvider<FlightEventPublisher> eventPublisherProvider,
            ObjectProvider<SoraAssessmentService> soraServiceProvider,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.flightRepository = flightRepository;
        this.flightMapper = flightMapper;
        this.droneClientService = droneClientService;
        this.hubClientService = hubClientService;
        this.stateMachine = stateMachine;
        this.anchoringEngine = anchoringEngine;
        this.feasibilityServiceProvider = feasibilityServiceProvider;
        this.eventPublisherProvider = eventPublisherProvider;
        this.soraServiceProvider = soraServiceProvider;
        this.transactionTemplateProvider = transactionTemplateProvider;
    }

    public FlightVm createFlight(FlightPostVm postVm) {
        FlightPlanningSupport.validateScheduleAndLimits(
                stateMachine,
                postVm.scheduledDeparture(),
                postVm.scheduledArrival(),
                postVm.waypoints() != null ? postVm.waypoints().size() : 0,
                postVm.plannedRoute() != null && postVm.plannedRoute().coordinates() != null
                        ? postVm.plannedRoute().coordinates().size()
                        : 0);

        String flightNumber = resolveFlightNumber(postVm.flightNumber());
        String droneId = postVm.droneId().trim();
        String depHubId = postVm.departureHubId().trim();
        String arrHubId = postVm.arrivalHubId().trim();

        SecurityContext callerContext = SecurityContextHolder.getContext();
        DroneBriefVm droneBrief;
        HubBriefVm depHub;
        HubBriefVm arrHub;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<Optional<DroneBriefVm>> droneFuture = CompletableFuture.supplyAsync(
                    FlightApplicationSupport.withSecurityContext(callerContext, () -> droneClientService.getDroneById(droneId)),
                    executor);
            CompletableFuture<Optional<HubBriefVm>> depHubFuture = CompletableFuture.supplyAsync(
                    FlightApplicationSupport.withSecurityContext(callerContext, () -> hubClientService.getHubById(depHubId)),
                    executor);
            CompletableFuture<Optional<HubBriefVm>> arrHubFuture = arrHubId.equals(depHubId)
                    ? depHubFuture
                    : CompletableFuture.supplyAsync(
                            FlightApplicationSupport.withSecurityContext(callerContext, () -> hubClientService.getHubById(arrHubId)),
                            executor);

            droneBrief = FlightApplicationSupport.joinUnchecked(droneFuture)
                    .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", droneId));
            FlightPlanningSupport.validateDroneScheduleAvailability(
                    flightRepository, droneId, postVm.scheduledDeparture(), postVm.scheduledArrival(),
                    postVm.minimumTurnaroundMinutes(), null);
            depHub = FlightApplicationSupport.joinUnchecked(depHubFuture)
                    .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", depHubId));
            arrHub = FlightApplicationSupport.joinUnchecked(arrHubFuture)
                    .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", arrHubId));
        }

        GeoJsonLineString plannedRoute = FlightPlanningSupport.buildPlannedRoute(anchoringEngine, postVm, depHub, arrHub);
        SoraAssessmentService soraService = resolve(soraServiceProvider);
        FlightEventPublisher publisher = resolve(eventPublisherProvider);
        TransactionTemplate txTemplate = resolve(transactionTemplateProvider);

        Supplier<Flight> createAction = () -> {
            Flight flight = flightMapper.toEntity(postVm);
            flight.setFlightNumber(flightNumber);
            flight.setPlannedRoute(plannedRoute);
            flight.setActualRoute(GeoJsonLineString.empty());
            flight.setStatus(FlightStatus.SCHEDULED);
            flight.setAuthorizationStatus(FlightAuthorizationStatus.PENDING);
            flight.setConformanceStatus(ConformanceStatus.CONFORMANT);
            flight.setOperationalIntentState(OperationalIntentState.PLANNED);
            if (flight.getPayloadWeightKg() == null) {
                flight.setPayloadWeightKg(0.0);
            }
            if (flight.getMinimumTurnaroundMinutes() == null || flight.getMinimumTurnaroundMinutes() < 0) {
                flight.setMinimumTurnaroundMinutes(postVm.minimumTurnaroundMinutes() != null
                        ? Math.max(0, postVm.minimumTurnaroundMinutes())
                        : 0);
            }
            if (postVm.arrivalStopoverType() != null && !postVm.arrivalStopoverType().isBlank()) {
                flight.setArrivalStopoverType(postVm.arrivalStopoverType().trim().toLowerCase());
            } else if (flight.getArrivalStopoverType() == null) {
                flight.setArrivalStopoverType("none");
            }
            FlightApplicationSupport.normalizeOperationProfile(flight, droneBrief, stateMachine);
            if (soraService != null) {
                soraService.applyAssessment(flight, droneBrief);
            }
            Flight persisted = flightRepository.saveAndFlush(flight);
            FlightApplicationSupport.publishEvent(publisher, FlightLifecycleEvent.FLIGHT_CREATED, persisted, null, null, null);
            return persisted;
        };

        Flight savedFlight = txTemplate != null ? txTemplate.execute(s -> createAction.get()) : createAction.get();
        FlightPlanningSupport.runAutomaticPreFlightFeasibility(
                resolve(feasibilityServiceProvider), savedFlight, postVm.waypoints(), droneBrief);
        log.info("Created new Flight plan ID: {} (Flight Number: {}) with vertical-anchored AGL GeoJSON route",
                savedFlight.getId(), savedFlight.getFlightNumber());
        return flightMapper.toVm(savedFlight);
    }

    public FlightVm updateFlight(String id, FlightPutVm putVm) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canEdit(flight.getStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Cannot edit an active, completed, cancelled, diverted, or emergency landing flight");
        }

        ZonedDateTime targetDep = putVm.scheduledDeparture() != null ? putVm.scheduledDeparture() : flight.getScheduledDeparture();
        ZonedDateTime targetArr = putVm.scheduledArrival() != null ? putVm.scheduledArrival() : flight.getScheduledArrival();
        FlightPlanningSupport.validateScheduleAndLimits(
                stateMachine, targetDep, targetArr,
                putVm.waypoints() != null ? putVm.waypoints().size() : 0,
                putVm.plannedRoute() != null && putVm.plannedRoute().coordinates() != null
                        ? putVm.plannedRoute().coordinates().size()
                        : 0);

        FlightPlanningSupport.UpdateRefs refs = FlightPlanningSupport.resolveUpdateReferences(
                flightRepository, droneClientService, hubClientService, flight, putVm, targetDep, targetArr);
        AtomicBoolean feasibilityChanged = new AtomicBoolean(false);
        SoraAssessmentService soraService = resolve(soraServiceProvider);
        FlightEventPublisher publisher = resolve(eventPublisherProvider);

        Flight updatedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    String prevDroneId = target.getDroneId();
                    String prevDepHubId = target.getDepartureHubId();
                    String prevArrHubId = target.getArrivalHubId();
                    Double prevPayload = target.getPayloadWeightKg();
                    Double prevCruisingAlt = target.getCruisingAltitudeM();
                    Double prevExpectedBattery = target.getExpectedInitialBatteryPct();
                    List<List<Double>> prevRouteCoords = target.getPlannedRoute() != null
                            ? target.getPlannedRoute().coordinates()
                            : null;
                    List<FlightWaypoint> prevWaypoints = target.getWaypoints() != null
                            ? List.copyOf(target.getWaypoints())
                            : null;

                    flightMapper.updateEntityFromPutVm(target, putVm);
                    FlightPlanningSupport.applyUpdatedRoutes(
                            anchoringEngine, flightMapper, target, putVm, refs.depHub(), refs.arrHub());

                    boolean depHubChanged = putVm.departureHubId() != null && !putVm.departureHubId().trim().equals(prevDepHubId);
                    boolean arrHubChanged = putVm.arrivalHubId() != null && !putVm.arrivalHubId().trim().equals(prevArrHubId);
                    List<List<Double>> nextRouteCoords = target.getPlannedRoute() != null
                            ? target.getPlannedRoute().coordinates()
                            : null;
                    boolean changed = (putVm.droneId() != null && !putVm.droneId().trim().equals(prevDroneId))
                            || depHubChanged || arrHubChanged
                            || (putVm.payloadWeightKg() != null && !Objects.equals(putVm.payloadWeightKg(), prevPayload))
                            || (putVm.cruisingAltitudeM() != null && !Objects.equals(putVm.cruisingAltitudeM(), prevCruisingAlt))
                            || (putVm.expectedInitialBatteryPct() != null
                                    && !Objects.equals(putVm.expectedInitialBatteryPct(), prevExpectedBattery))
                            || ((putVm.plannedRoute() != null || putVm.waypoints() != null || depHubChanged || arrHubChanged)
                                    && !Objects.equals(nextRouteCoords, prevRouteCoords))
                            || FlightRouteAndTelemetrySupport.hasWaypointFeasibilityChange(prevWaypoints, putVm.waypoints());

                    if (changed) {
                        feasibilityChanged.set(true);
                        if (target.getFeasibilityOverride() != null && !target.getFeasibilityOverride().isBlank()) {
                            target.setFeasibilityOverride(null);
                            log.info("Flight {} feasibility parameters changed; clearing previous ATC feasibility override", id);
                        }
                    }
                    FlightApplicationSupport.normalizeOperationProfile(target, refs.drone(), stateMachine);
                    if (soraService != null) {
                        soraService.applyAssessment(target, refs.drone());
                    }
                    if (target.getStatus() == FlightStatus.AUTHORIZED) {
                        target.setStatus(FlightStatus.SCHEDULED);
                        target.setAuthorizationStatus(FlightAuthorizationStatus.PENDING);
                        target.setOperationalIntentState(OperationalIntentState.PLANNED);
                        target.setActivationDeadline(null);
                        log.info("Flight {} was modified after authorization; resetting to SCHEDULED/PENDING", id);
                    }
                    Flight persisted = flightRepository.saveAndFlush(target);
                    FlightApplicationSupport.publishEvent(publisher, FlightLifecycleEvent.FLIGHT_UPDATED, persisted, null, null, null);
                    return persisted;
                });

        if (feasibilityChanged.get()) {
            FlightPlanningSupport.runAutomaticPreFlightFeasibility(
                    resolve(feasibilityServiceProvider), updatedFlight, putVm.waypoints(), refs.drone());
        }
        log.info("Updated Flight plan with ID: {}", id);
        return flightMapper.toVm(updatedFlight);
    }

    private String resolveFlightNumber(String rawNumber) {
        if (rawNumber != null && !rawNumber.isBlank()) {
            String normalized = rawNumber.trim().toUpperCase();
            if (flightRepository.existsByFlightNumber(normalized)) {
                throw new DuplicatedException(MessageCode.FLIGHT_NUMBER_ALREADY_EXISTED, "flightNumber", normalized);
            }
            return normalized;
        }
        return BusinessCodeGenerator.generateUnique(CodePatternRule.FLIGHT_NUMBER, flightRepository::existsByFlightNumber);
    }

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
