package com.utm.flight.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flight.config.FeasibilityConfig;
import com.utm.flight.kafka.FlightEventPublisher;
import com.utm.flight.mapper.FlightMapper;
import com.utm.flight.model.Flight;
import com.utm.flight.model.FlightWaypoint;
import com.utm.flight.model.GeoJsonLineString;
import com.utm.flight.model.enumeration.ConformanceStatus;
import com.utm.flight.model.enumeration.FlightAuthorizationStatus;
import com.utm.flight.model.enumeration.FlightStatus;
import com.utm.flight.model.enumeration.FlightType;
import com.utm.flight.model.enumeration.IdentificationTechnology;
import com.utm.flight.model.enumeration.LostC2LinkProcedure;
import com.utm.flight.model.enumeration.OperationCategory;
import com.utm.flight.model.enumeration.OperationalIntentState;
import com.utm.flight.model.enumeration.PopulationDensityClass;
import com.utm.flight.model.enumeration.SailLevel;
import com.utm.flight.model.enumeration.Verdict;
import com.utm.flight.model.enumeration.VisualLineOfSightMode;
import com.utm.flight.repository.FlightRepository;
import com.utm.flight.service.client.AirspaceClientService;
import com.utm.flight.service.client.DroneClientService;
import com.utm.flight.service.client.HubClientService;
import com.utm.flight.service.client.MissionClientService;
import com.utm.flight.service.client.TelemetryClientService;
import com.utm.flight.viewmodel.client.AirspacePathCheckResultVm;
import com.utm.flight.viewmodel.client.DroneBriefVm;
import com.utm.flight.viewmodel.client.HubBriefVm;
import com.utm.flight.viewmodel.client.TelemetryBriefVm;
import com.utm.flight.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flight.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flight.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flight.viewmodel.feasibility.FeasibilityCheckPostVm;
import com.utm.flight.viewmodel.feasibility.FeasibilityResultVm;
import com.utm.flight.viewmodel.feasibility.MissionProfileVm;
import com.utm.flight.viewmodel.flight.FlightAbortVm;
import com.utm.flight.viewmodel.flight.FlightContingencyActionVm;
import com.utm.flight.viewmodel.flight.FlightDivertPostVm;
import com.utm.flight.viewmodel.flight.FlightListVm;
import com.utm.flight.viewmodel.flight.FlightPostVm;
import com.utm.flight.viewmodel.flight.FlightPutVm;
import com.utm.flight.viewmodel.flight.FlightRejectVm;
import com.utm.flight.viewmodel.flight.FlightRthPostVm;
import com.utm.flight.viewmodel.flight.FlightVm;
import com.utm.flight.viewmodel.flight.FlightWaypointVm;
import com.utm.flight.viewmodel.flight.GeoJsonLineStringVm;
import com.utm.flight.viewmodel.flight.SoraAssessmentVm;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

@Service
@Slf4j
public class FlightServiceImpl implements FlightService {

    private static final double EARTH_RADIUS_M = 6_371_000.0;
    private static final double HUB_ANCHOR_THRESHOLD_M = 30.0;
    private static final double DEFAULT_CRUISING_ALT_AGL = 50.0;
    private static final double TAKEOFF_SAFE_CLEARANCE_M = 20.0;
    private static final double SLANT_CLIMB_GRADIENT = 0.30;
    private static final double MIN_SLANT_LEG_DISTANCE_M = 80.0;
    private static final double MAX_WAYPOINT_SLANT_FRACTION = 0.45;
    private static final double MAX_DIRECT_HUB_SLANT_FRACTION = 0.38;
    private static final long EXTERNAL_TELEMETRY_FRESHNESS_SEC = 30L;
    private static final long OI_MAX_PLAN_HORIZON_DAYS = 30L;
    private static final int OI_MAX_VERTICES = 10_000;
    private static final long ACTIVATION_GRACE_MINUTES = 15L;
    private static final long HUB_DEPARTURE_PREP_MINUTES = 5L;
    private static final long HUB_DEPARTURE_CLIMB_MINUTES = 3L;
    private static final long HUB_ARRIVAL_APPROACH_MINUTES = 3L;
    private static final long HUB_DEFAULT_ARRIVAL_TURNAROUND_MINUTES = 10L;
    private static final long HUB_CAPACITY_QUERY_PADDING_MINUTES = 60L;
    private static final List<FlightStatus> SCHEDULE_CONFLICT_STATUSES = List.of(
            FlightStatus.PLANNED,
            FlightStatus.SCHEDULED,
            FlightStatus.AUTHORIZED,
            FlightStatus.ACTIVE,
            FlightStatus.DIVERTED);
    private static final List<FlightStatus> CAPACITY_CONFLICT_STATUSES = List.of(
            FlightStatus.ACTIVE,
            FlightStatus.AUTHORIZED);

    private final FlightRepository flightRepository;
    private final FlightMapper flightMapper;
    private final DroneClientService droneClientService;
    private final HubClientService hubClientService;
    private final AirspaceClientService airspaceClientService;
    private final TelemetryClientService telemetryClientService;
    private final WeatherFeedReader weatherFeedReader;
    private final FeasibilityService feasibilityService;
    private final FlightEventPublisher flightEventPublisher;
    private final MissionClientService missionClientService;
    private final LocalTrajectory4DChecker trajectory4DChecker;
    private final EnergyModelService energyModelService;
    private final TransactionTemplate transactionTemplate;

    @Autowired(required = false)
    private FlightConformanceService conformanceService;

    void setConformanceService(FlightConformanceService conformanceService) {
        this.conformanceService = conformanceService;
    }

    @Autowired(required = false)
    private SoraAssessmentService soraAssessmentService;

    void setSoraAssessmentService(SoraAssessmentService soraAssessmentService) {
        this.soraAssessmentService = soraAssessmentService;
    }

    @Value("${utm.flight.departure-gps-max-distance-m:150.0}")
    private double departureGpsMaxDistanceM = 150.0;

    void setDepartureGpsMaxDistanceM(double departureGpsMaxDistanceM) {
        this.departureGpsMaxDistanceM = Math.max(10.0, departureGpsMaxDistanceM);
    }

    public FlightServiceImpl(
            FlightRepository flightRepository,
            FlightMapper flightMapper,
            DroneClientService droneClientService,
            HubClientService hubClientService,
            AirspaceClientService airspaceClientService,
            TelemetryClientService telemetryClientService,
            WeatherFeedReader weatherFeedReader,
            FeasibilityService feasibilityService,
            FlightEventPublisher flightEventPublisher,
            MissionClientService missionClientService,
            LocalTrajectory4DChecker trajectory4DChecker,
            EnergyModelService energyModelService) {
        this(flightRepository, flightMapper, droneClientService, hubClientService,
                airspaceClientService, telemetryClientService, weatherFeedReader,
                feasibilityService, flightEventPublisher, missionClientService,
                trajectory4DChecker, energyModelService, null);
    }

    @Autowired
    public FlightServiceImpl(
            FlightRepository flightRepository,
            FlightMapper flightMapper,
            DroneClientService droneClientService,
            HubClientService hubClientService,
            @Autowired(required = false) AirspaceClientService airspaceClientService,
            @Autowired(required = false) TelemetryClientService telemetryClientService,
            @Autowired(required = false) WeatherFeedReader weatherFeedReader,
            @Autowired(required = false) FeasibilityService feasibilityService,
            @Autowired(required = false) FlightEventPublisher flightEventPublisher,
            @Autowired(required = false) MissionClientService missionClientService,
            @Autowired(required = false) LocalTrajectory4DChecker trajectory4DChecker,
            @Autowired(required = false) EnergyModelService energyModelService,
            @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.flightRepository = flightRepository;
        this.flightMapper = flightMapper;
        this.droneClientService = droneClientService;
        this.hubClientService = hubClientService;
        this.airspaceClientService = airspaceClientService;
        this.telemetryClientService = telemetryClientService;
        this.weatherFeedReader = weatherFeedReader;
        this.feasibilityService = feasibilityService;
        this.flightEventPublisher = flightEventPublisher;
        this.missionClientService = missionClientService;
        this.trajectory4DChecker = trajectory4DChecker;
        this.energyModelService = energyModelService;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, int limit, int offset) {
        return getFlights(status, authorizationStatus, pilotId, droneId, executionId, null, null, limit, offset);
    }

    @Override
    @Transactional(readOnly = true)
    public FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, String hubId, String flightType, int limit, int offset) {
        return getFlights(status, authorizationStatus, pilotId, droneId, executionId, hubId, flightType, null, null,
                limit, offset);
    }

    @Override
    @Transactional(readOnly = true)
    public FlightListVm getFlights(String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, String hubId, String flightType, ZonedDateTime from, ZonedDateTime to,
            int limit, int offset) {
        Specification<Flight> spec = buildSpecification(
                status, authorizationStatus, pilotId, droneId, executionId, hubId, flightType, from, to);

        if (limit <= 0) {
            List<Flight> all = flightRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn"));
            return FlightListVm.of(flightMapper.toVmList(all), all.size());
        }

        int pageIndex = Math.max(0, offset) / limit;
        PageRequest pageRequest = PageRequest.of(pageIndex, limit, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<Flight> page = flightRepository.findAll(spec, pageRequest);
        return FlightListVm.of(flightMapper.toVmList(page.getContent()), page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public List<FlightVm> getAllFlights(String status, String pilotId, String droneId) {
        Specification<Flight> spec = buildSpecification(status, null, pilotId, droneId, null, null, null, null, null);
        return flightMapper.toVmList(flightRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn")));
    }

    private Specification<Flight> buildSpecification(String status, String authorizationStatus, String pilotId,
            String droneId, String executionId, String hubId, String flightType, ZonedDateTime from, ZonedDateTime to) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null && !status.isBlank()) {
                List<FlightStatus> statuses = new ArrayList<>();
                for (String rawPart : status.split(",")) {
                    String trimmedPart = rawPart.trim();
                    if (trimmedPart.isBlank()) {
                        continue;
                    }
                    try {
                        statuses.add(FlightStatus.fromValue(trimmedPart));
                    } catch (IllegalArgumentException e) {
                        log.warn("Invalid flight status query parameter: {}", trimmedPart);
                    }
                }
                if (!statuses.isEmpty()) {
                    predicates.add(statuses.size() == 1
                            ? cb.equal(root.get("status"), statuses.getFirst())
                            : root.get("status").in(statuses));
                }
            }
            if (authorizationStatus != null && !authorizationStatus.isBlank()) {
                try {
                    FlightAuthorizationStatus authStatus = FlightAuthorizationStatus
                            .fromValue(authorizationStatus.trim());
                    predicates.add(cb.equal(root.get("authorizationStatus"), authStatus));
                } catch (IllegalArgumentException e) {
                    log.warn("Invalid authorization status query parameter: {}", authorizationStatus);
                }
            }
            if (pilotId != null && !pilotId.isBlank()) {
                predicates.add(cb.equal(root.get("pilotId"), pilotId.trim()));
            }
            if (droneId != null && !droneId.isBlank()) {
                predicates.add(cb.equal(root.get("droneId"), droneId.trim()));
            }
            if (executionId != null && !executionId.isBlank()) {
                predicates.add(cb.equal(root.get("executionId"), executionId.trim()));
            }
            if (hubId != null && !hubId.isBlank()) {
                String trimmedHub = hubId.trim();
                predicates.add(cb.or(
                        cb.equal(root.get("departureHubId"), trimmedHub),
                        cb.equal(root.get("arrivalHubId"), trimmedHub)));
            }
            if (flightType != null && !flightType.isBlank()) {
                try {
                    FlightType ft = FlightType.fromValue(flightType.trim());
                    predicates.add(cb.equal(root.get("flightType"), ft));
                } catch (IllegalArgumentException e) {
                    log.warn("Invalid flightType query parameter: {}", flightType);
                }
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("scheduledDeparture"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("scheduledDeparture"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    @Override
    @Transactional(readOnly = true)
    public FlightVm getFlightById(String id) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        return flightMapper.toVm(flight);
    }

    @Override
    public FlightVm createFlight(FlightPostVm flightPostVm) {
        validateScheduleWindow(flightPostVm.scheduledDeparture(), flightPostVm.scheduledArrival());
        validateStrategicPlanHorizon(flightPostVm.scheduledDeparture(), flightPostVm.scheduledArrival());
        validateStrategicVertexLimit(
                flightPostVm.waypoints() != null ? flightPostVm.waypoints().size() : 0,
                flightPostVm.plannedRoute() != null && flightPostVm.plannedRoute().coordinates() != null
                        ? flightPostVm.plannedRoute().coordinates().size()
                        : 0);

        String flightNumber;
        if (flightPostVm.flightNumber() != null && !flightPostVm.flightNumber().isBlank()) {
            flightNumber = flightPostVm.flightNumber().trim().toUpperCase();
            if (flightRepository.existsByFlightNumber(flightNumber)) {
                throw new DuplicatedException(
                        MessageCode.FLIGHT_NUMBER_ALREADY_EXISTED,
                        "flightNumber",
                        flightNumber);
            }
        } else {
            flightNumber = BusinessCodeGenerator.generateUnique(
                    CodePatternRule.FLIGHT_NUMBER,
                    flightRepository::existsByFlightNumber);
        }

        String droneId = flightPostVm.droneId().trim();
        String depHubId = flightPostVm.departureHubId().trim();
        String arrHubId = flightPostVm.arrivalHubId().trim();
        SecurityContext callerContext = SecurityContextHolder.getContext();
        DroneBriefVm droneBrief;
        HubBriefVm depHub;
        HubBriefVm arrHub;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<Optional<DroneBriefVm>> droneFuture = CompletableFuture.supplyAsync(
                    withSecurityContext(callerContext, () -> droneClientService.getDroneById(droneId)), executor);
            CompletableFuture<Optional<HubBriefVm>> depHubFuture = CompletableFuture.supplyAsync(
                    withSecurityContext(callerContext, () -> hubClientService.getHubById(depHubId)), executor);
            CompletableFuture<Optional<HubBriefVm>> arrHubFuture = arrHubId.equals(depHubId)
                    ? depHubFuture
                    : CompletableFuture.supplyAsync(
                            withSecurityContext(callerContext, () -> hubClientService.getHubById(arrHubId)), executor);

            droneBrief = joinUnchecked(droneFuture)
                    .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", droneId));
            validateDroneScheduleAvailability(droneId, flightPostVm.scheduledDeparture(), flightPostVm.scheduledArrival(),
                    flightPostVm.minimumTurnaroundMinutes(), null);
            depHub = joinUnchecked(depHubFuture)
                    .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", depHubId));
            arrHub = joinUnchecked(arrHubFuture)
                    .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", arrHubId));
        }

        GeoJsonLineString plannedRoute = buildPlannedRoute(flightPostVm, depHub, arrHub);

        java.util.function.Supplier<Flight> createAction = () -> {
            Flight flight = flightMapper.toEntity(flightPostVm);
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
                flight.setMinimumTurnaroundMinutes(
                        flightPostVm.minimumTurnaroundMinutes() != null
                                ? Math.max(0, flightPostVm.minimumTurnaroundMinutes())
                                : 0);
            }
            if (flightPostVm.arrivalStopoverType() != null && !flightPostVm.arrivalStopoverType().isBlank()) {
                flight.setArrivalStopoverType(flightPostVm.arrivalStopoverType().trim().toLowerCase());
            } else if (flight.getArrivalStopoverType() == null) {
                flight.setArrivalStopoverType("none");
            }
            normalizeOperationProfile(flight, droneBrief);
            if (soraAssessmentService != null) {
                soraAssessmentService.applyAssessment(flight, droneBrief);
            }
            Flight persisted = flightRepository.saveAndFlush(flight);
            publishEvent(FlightLifecycleEvent.FLIGHT_CREATED, persisted, null, null, null);
            return persisted;
        };

        Flight savedFlight = transactionTemplate != null
                ? transactionTemplate.execute(status -> createAction.get())
                : createAction.get();
        runAutomaticPreFlightFeasibility(savedFlight, flightPostVm.waypoints(), droneBrief);

        log.info("Created new Flight plan ID: {} (Flight Number: {}) with vertical-anchored AGL GeoJSON route",
                savedFlight.getId(), savedFlight.getFlightNumber());
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm updateFlight(String id, FlightPutVm flightPutVm) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (flight.getStatus() == FlightStatus.ACTIVE || flight.getStatus() == FlightStatus.COMPLETED
                || flight.getStatus() == FlightStatus.CANCELLED || flight.getStatus() == FlightStatus.EMERGENCY_LANDING
                || flight.getStatus() == FlightStatus.DIVERTED) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Cannot edit an active, completed, cancelled, diverted, or emergency landing flight");
        }

        ZonedDateTime targetDep = flightPutVm.scheduledDeparture() != null
                ? flightPutVm.scheduledDeparture()
                : flight.getScheduledDeparture();
        ZonedDateTime targetArr = flightPutVm.scheduledArrival() != null
                ? flightPutVm.scheduledArrival()
                : flight.getScheduledArrival();
        validateScheduleWindow(targetDep, targetArr);
        validateStrategicPlanHorizon(targetDep, targetArr);
        validateStrategicVertexLimit(
                flightPutVm.waypoints() != null ? flightPutVm.waypoints().size() : 0,
                flightPutVm.plannedRoute() != null && flightPutVm.plannedRoute().coordinates() != null
                        ? flightPutVm.plannedRoute().coordinates().size()
                        : 0);

        boolean hasNewDrone = flightPutVm.droneId() != null && !flightPutVm.droneId().isBlank();
        String targetDroneId = hasNewDrone ? flightPutVm.droneId().trim() : flight.getDroneId();
        boolean hasNewDepHub = flightPutVm.departureHubId() != null && !flightPutVm.departureHubId().isBlank();
        boolean hasNewArrHub = flightPutVm.arrivalHubId() != null && !flightPutVm.arrivalHubId().isBlank();
        String targetDepHubId = hasNewDepHub ? flightPutVm.departureHubId().trim() : flight.getDepartureHubId();
        String targetArrHubId = hasNewArrHub ? flightPutVm.arrivalHubId().trim() : flight.getArrivalHubId();
        boolean needsHubResolution = hasNewDepHub
                || hasNewArrHub
                || (flightPutVm.plannedRoute() != null && flightPutVm.plannedRoute().coordinates() != null
                        && !flightPutVm.plannedRoute().coordinates().isEmpty())
                || (flightPutVm.waypoints() != null && flightPutVm.waypoints().size() >= 2);

        SecurityContext callerContext = SecurityContextHolder.getContext();
        DroneBriefVm resolvedDrone;
        HubBriefVm resolvedDepHub = null;
        HubBriefVm resolvedArrHub = null;
        boolean fetchDepUpfront = needsHubResolution && (hasNewDepHub || (!hasNewArrHub && targetDepHubId != null && !targetDepHubId.isBlank()));
        boolean fetchArrUpfront = needsHubResolution && (hasNewArrHub || (!hasNewDepHub && targetArrHubId != null && !targetArrHubId.isBlank()));
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<Optional<DroneBriefVm>> droneFuture = (droneClientService != null && targetDroneId != null)
                    ? CompletableFuture.supplyAsync(
                            withSecurityContext(callerContext, () -> droneClientService.getDroneById(targetDroneId)),
                            executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<HubBriefVm>> depHubFuture = fetchDepUpfront
                    ? CompletableFuture.supplyAsync(
                            withSecurityContext(callerContext, () -> hubClientService.getHubById(targetDepHubId)),
                            executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<HubBriefVm>> arrHubFuture = fetchArrUpfront
                    ? (fetchDepUpfront && Objects.equals(targetArrHubId, targetDepHubId)
                            ? depHubFuture
                            : CompletableFuture.supplyAsync(
                                    withSecurityContext(callerContext, () -> hubClientService.getHubById(targetArrHubId)),
                                    executor))
                    : CompletableFuture.completedFuture(Optional.empty());

            Optional<DroneBriefVm> droneOpt = joinUnchecked(droneFuture);
            if (hasNewDrone && droneOpt.isEmpty()) {
                throw new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", targetDroneId);
            }
            resolvedDrone = droneOpt.orElse(null);

            if (flightPutVm.droneId() != null || flightPutVm.scheduledDeparture() != null
                    || flightPutVm.scheduledArrival() != null) {
                validateDroneScheduleAvailability(targetDroneId, targetDep, targetArr,
                        flight.getMinimumTurnaroundMinutes(), flight.getId());
            }
            if (needsHubResolution) {
                if (fetchDepUpfront) {
                    Optional<HubBriefVm> depOpt = joinUnchecked(depHubFuture);
                    if (hasNewDepHub && depOpt.isEmpty()) {
                        throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", targetDepHubId);
                    }
                    resolvedDepHub = depOpt.orElse(null);
                }
                if (fetchArrUpfront) {
                    Optional<HubBriefVm> arrOpt = joinUnchecked(arrHubFuture);
                    if (hasNewArrHub && arrOpt.isEmpty()) {
                        throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", targetArrHubId);
                    }
                    resolvedArrHub = arrOpt.orElse(null);
                }
                if (!fetchDepUpfront && targetDepHubId != null && !targetDepHubId.isBlank()) {
                    resolvedDepHub = Objects.equals(targetDepHubId, targetArrHubId)
                            ? resolvedArrHub
                            : hubClientService.getHubById(targetDepHubId).orElse(null);
                }
                if (!fetchArrUpfront && targetArrHubId != null && !targetArrHubId.isBlank()) {
                    resolvedArrHub = Objects.equals(targetArrHubId, targetDepHubId)
                            ? resolvedDepHub
                            : hubClientService.getHubById(targetArrHubId).orElse(null);
                }
            }
        }

        final HubBriefVm depHub = resolvedDepHub;
        final HubBriefVm arrHub = resolvedArrHub;
        AtomicBoolean feasibilityChanged = new AtomicBoolean(false);

        Flight updatedFlight = runFlightMutation(id, flight, target -> {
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

            flightMapper.updateEntityFromPutVm(target, flightPutVm);

            if (flightPutVm.plannedRoute() != null
                    && flightPutVm.plannedRoute().coordinates() != null
                    && !flightPutVm.plannedRoute().coordinates().isEmpty()) {
                target.setPlannedRoute(ensureVerticalHubShafts(
                        flightPutVm.plannedRoute(), depHub, arrHub, target.getCruisingAltitudeM()));
            } else if (flightPutVm.plannedRoute() != null) {
                target.setPlannedRoute(GeoJsonLineString.of(flightPutVm.plannedRoute().coordinates()));
            } else if (flightPutVm.waypoints() != null && flightPutVm.waypoints().size() >= 2) {
                List<List<Double>> anchored = anchorWaypointsWithHubs(
                        flightPutVm.waypoints(), depHub, arrHub, target.getCruisingAltitudeM());
                if (anchored.size() >= 2) {
                    target.setPlannedRoute(GeoJsonLineString.of(anchored));
                }
            } else if (flightPutVm.departureHubId() != null || flightPutVm.arrivalHubId() != null) {
                List<FlightWaypointVm> existingWps = target.getWaypoints() != null
                        ? flightMapper.toWaypointVms(target.getWaypoints())
                        : List.of();
                List<List<Double>> anchored = anchorWaypointsWithHubs(
                        existingWps != null ? existingWps : List.of(), depHub, arrHub, target.getCruisingAltitudeM());
                if (anchored.size() >= 2) {
                    target.setPlannedRoute(GeoJsonLineString.of(anchored));
                }
            }

            if (flightPutVm.actualRoute() != null) {
                target.setActualRoute(GeoJsonLineString.of(flightPutVm.actualRoute().coordinates()));
            }

            List<List<Double>> nextRouteCoords = target.getPlannedRoute() != null
                    ? target.getPlannedRoute().coordinates()
                    : null;
            boolean droneChanged = flightPutVm.droneId() != null
                    && !flightPutVm.droneId().trim().equals(prevDroneId);
            boolean depHubChanged = flightPutVm.departureHubId() != null
                    && !flightPutVm.departureHubId().trim().equals(prevDepHubId);
            boolean arrHubChanged = flightPutVm.arrivalHubId() != null
                    && !flightPutVm.arrivalHubId().trim().equals(prevArrHubId);
            boolean payloadChanged = flightPutVm.payloadWeightKg() != null
                    && !Objects.equals(flightPutVm.payloadWeightKg(), prevPayload);
            boolean cruisingAltChanged = flightPutVm.cruisingAltitudeM() != null
                    && !Objects.equals(flightPutVm.cruisingAltitudeM(), prevCruisingAlt);
            boolean expectedBatteryChanged = flightPutVm.expectedInitialBatteryPct() != null
                    && !Objects.equals(flightPutVm.expectedInitialBatteryPct(), prevExpectedBattery);
            boolean routeChanged = (flightPutVm.plannedRoute() != null
                    || flightPutVm.waypoints() != null
                    || depHubChanged
                    || arrHubChanged)
                    && !Objects.equals(nextRouteCoords, prevRouteCoords);
            boolean waypointsChanged = hasWaypointFeasibilityChange(prevWaypoints, flightPutVm.waypoints());

            if (droneChanged || depHubChanged || arrHubChanged || payloadChanged
                    || cruisingAltChanged || expectedBatteryChanged || routeChanged || waypointsChanged) {
                feasibilityChanged.set(true);
                if (target.getFeasibilityOverride() != null && !target.getFeasibilityOverride().isBlank()) {
                    target.setFeasibilityOverride(null);
                    log.info("Flight {} feasibility parameters changed; clearing previous ATC feasibility override", id);
                }
            }

            normalizeOperationProfile(target, resolvedDrone);
            if (soraAssessmentService != null) {
                soraAssessmentService.applyAssessment(target, resolvedDrone);
            }

            if (target.getStatus() == FlightStatus.AUTHORIZED) {
                target.setStatus(FlightStatus.SCHEDULED);
                target.setAuthorizationStatus(FlightAuthorizationStatus.PENDING);
                target.setOperationalIntentState(OperationalIntentState.PLANNED);
                target.setActivationDeadline(null);
                log.info("Flight {} was modified after authorization; resetting to SCHEDULED/PENDING", id);
            }

            Flight persisted = flightRepository.saveAndFlush(target);
            publishEvent(FlightLifecycleEvent.FLIGHT_UPDATED, persisted, null, null, null);
            return persisted;
        });

        if (feasibilityChanged.get()) {
            runAutomaticPreFlightFeasibility(updatedFlight, flightPutVm.waypoints(), resolvedDrone);
        }
        log.info("Updated Flight plan with ID: {}", id);
        return flightMapper.toVm(updatedFlight);
    }

    @Override
    public FlightVm authorizeFlight(String id) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if ((flight.getStatus() != FlightStatus.PLANNED && flight.getStatus() != FlightStatus.SCHEDULED)
                || flight.getAuthorizationStatus() != FlightAuthorizationStatus.PENDING) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Only planned/scheduled flights with pending authorization can be authorized");
        }

        boolean hasOverride = flight.getFeasibilityOverride() != null && !flight.getFeasibilityOverride().isBlank();
        if (flight.getFeasibilityVerdict() == Verdict.NO_GO && !hasOverride) {
            throw new BadRequestException(MessageCode.FLIGHT_FEASIBILITY_OVERRIDE_REQUIRED,
                    "verdict", flight.getFeasibilityVerdict().getValue());
        }

        validateAnnexIvCompleteness(flight);
        String depHubId = flight.getDepartureHubId();
        String arrHubId = flight.getArrivalHubId();
        SecurityContext callerContext = SecurityContextHolder.getContext();
        DroneBriefVm droneBrief;
        SoraAssessmentVm latestSora;
        List<String> preemptedIds;
        java.util.Map<String, Object> weatherSnap = null;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<DroneBriefVm> droneFuture = (droneClientService != null && flight.getDroneId() != null)
                    ? CompletableFuture.supplyAsync(
                            withSecurityContext(callerContext,
                                    () -> droneClientService.getDroneById(flight.getDroneId()).orElse(null)),
                            executor)
                    : CompletableFuture.completedFuture(null);
            CompletableFuture<Void> airspaceFuture = CompletableFuture.runAsync(
                    withSecurityContextRunnable(callerContext,
                            () -> FlightAuthorizationSafetyGuard.validateAirspaceCompliance(airspaceClientService, flight)),
                    executor);
            CompletableFuture<List<String>> conflictFuture = CompletableFuture.supplyAsync(
                    withSecurityContext(callerContext,
                            () -> FlightAuthorizationSafetyGuard.validateStrategicTrajectoryDeconfliction(trajectory4DChecker, flight)),
                    executor);
            CompletableFuture<Optional<HubBriefVm>> depHubFuture = (depHubId != null && !depHubId.isBlank() && hubClientService != null)
                    ? CompletableFuture.supplyAsync(
                            withSecurityContext(callerContext, () -> hubClientService.getHubById(depHubId)), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<HubBriefVm>> arrHubFuture = (arrHubId != null && !arrHubId.isBlank() && hubClientService != null)
                    ? (arrHubId.equals(depHubId) ? depHubFuture : CompletableFuture.supplyAsync(
                            withSecurityContext(callerContext, () -> hubClientService.getHubById(arrHubId)), executor))
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<DegradedData<WeatherGoNoGoSnapshot>> weatherFuture = (weatherFeedReader != null && depHubId != null)
                    ? CompletableFuture.supplyAsync(
                            withSecurityContext(callerContext, () -> weatherFeedReader.getWeatherGoNoGo(depHubId)), executor)
                    : CompletableFuture.completedFuture(DegradedData.unavailable("weather-ais-redis"));

            droneBrief = joinUnchecked(droneFuture);
            latestSora = soraAssessmentService != null
                    ? soraAssessmentService.assess(flight, droneBrief)
                    : flight.getSoraAssessmentJson();
            if ((latestSora != null && (latestSora.sailLevel() == SailLevel.CERTIFIED
                    || Boolean.TRUE.equals(latestSora.certifiedCategoryRequired())))
                    || flight.getSailLevel() == SailLevel.CERTIFIED) {
                Integer finalGrc = latestSora != null ? latestSora.finalGrc() : flight.getFinalGrc();
                throw new BadRequestException(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED,
                        "finalGrc", finalGrc != null ? String.valueOf(finalGrc) : "8+");
            }

            joinUnchecked(airspaceFuture);
            preemptedIds = joinUnchecked(conflictFuture);
            validateHubCapacity(flight, depHubId, joinUnchecked(depHubFuture).orElse(null), true);
            validateHubCapacity(flight, arrHubId, joinUnchecked(arrHubFuture).orElse(null), false);
            DegradedData<WeatherGoNoGoSnapshot> weatherData = joinUnchecked(weatherFuture);
            logWeatherDegradation("authorizeFlight", depHubId, weatherData);
            weatherSnap = toWeatherSnapshot(weatherData);
        }
        if (!hasOverride && !Boolean.TRUE.equals(flight.getSpecialOperation())
                && weatherSnap != null && "NO_GO".equalsIgnoreCase(String.valueOf(weatherSnap.get("verdict")))) {
            throw new BadRequestException(MessageCode.FLIGHT_ACTIVATION_WEATHER_BLOCKED,
                    "hubId", flight.getDepartureHubId(),
                    "verdict", "NO_GO");
        }
        final java.util.Map<String, Object> finalWeatherSnap = weatherSnap;
        final List<String> finalPreemptedIds = preemptedIds;
        final SoraAssessmentVm finalSora = latestSora;

        Flight savedFlight = runFlightMutation(id, flight, target -> {
            if ((target.getStatus() != FlightStatus.PLANNED && target.getStatus() != FlightStatus.SCHEDULED)
                    || target.getAuthorizationStatus() != FlightAuthorizationStatus.PENDING) {
                throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                        "Only planned/scheduled flights with pending authorization can be authorized");
            }
            if (soraAssessmentService != null) {
                if (finalSora != null) {
                    soraAssessmentService.applyAssessment(target, finalSora);
                } else {
                    soraAssessmentService.applyAssessment(target, droneBrief);
                }
            }
            target.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
            target.setStatus(FlightStatus.AUTHORIZED);
            target.setOperationalIntentState(OperationalIntentState.ACCEPTED);
            if (target.getAuthorizationUuid() == null || target.getAuthorizationUuid().isBlank()) {
                target.setAuthorizationUuid(UUID.randomUUID().toString());
            }
            if (target.getScheduledDeparture() != null) {
                ZonedDateTime baseDeadline = target.getScheduledDeparture().plusMinutes(ACTIVATION_GRACE_MINUTES);
                ZonedDateTime cappedDeadline = (target.getScheduledArrival() != null
                        && baseDeadline.isAfter(target.getScheduledArrival()))
                                ? target.getScheduledArrival()
                                : baseDeadline;
                target.setActivationDeadline(cappedDeadline);
            }
            if (target.getAuthorizationNumber() == null || target.getAuthorizationNumber().isBlank()) {
                target.setAuthorizationNumber(BusinessCodeGenerator.generateUnique(
                        new CodePatternRule("AUTH", "yyyyMMdd", 4, "-"),
                        flightRepository::existsByAuthorizationNumber));
            }
            try {
                target.setAuthorizedBy(AuthenticationUtils.extractUserId());
            } catch (Exception ignored) {
                target.setAuthorizedBy("ATC");
            }
            target.setAuthorizedAt(ZonedDateTime.now());
            if (finalWeatherSnap != null) {
                target.setWeatherConditions(finalWeatherSnap);
            }
            if (finalPreemptedIds != null && !finalPreemptedIds.isEmpty()) {
                String preemptionNote = "Volume4D priority preemption over flight(s): "
                        + String.join(", ", finalPreemptedIds);
                target.setNotes(target.getNotes() != null && !target.getNotes().isBlank()
                        ? target.getNotes() + "\n" + preemptionNote
                        : preemptionNote);
                log.warn("Flight {} authorized with Volume4D preemption over {} flight(s): {}",
                        target.getId(), finalPreemptedIds.size(), String.join(", ", finalPreemptedIds));
            }
            Flight persisted = flightRepository.saveAndFlush(target);
            publishEvent(FlightLifecycleEvent.FLIGHT_AUTHORIZED, persisted, null, null, null);
            return persisted;
        });
        log.info("Flight ID: {} authorized by ATC", id);
        return flightMapper.toVm(savedFlight);
    }

    @Override
    @Transactional
    public FlightVm rejectFlight(String id, FlightRejectVm rejectVm) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if ((flight.getStatus() != FlightStatus.PLANNED && flight.getStatus() != FlightStatus.SCHEDULED
                && flight.getStatus() != FlightStatus.AUTHORIZED)
                || flight.getAuthorizationStatus() == FlightAuthorizationStatus.REJECTED) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Cannot reject a flight that is active, completed, cancelled, or already rejected");
        }

        flight.setAuthorizationStatus(FlightAuthorizationStatus.REJECTED);
        flight.setStatus(FlightStatus.CANCELLED);
        flight.setOperationalIntentState(OperationalIntentState.ENDED);
        String reason = null;
        if (rejectVm != null && rejectVm.reason() != null && !rejectVm.reason().isBlank()) {
            reason = rejectVm.reason().trim();
            String updatedNotes = (flight.getNotes() != null ? flight.getNotes() + "\n" : "") + "Rejected reason: "
                    + reason;
            flight.setNotes(updatedNotes);
        }

        Flight savedFlight = flightRepository.saveAndFlush(flight);
        publishEvent(FlightLifecycleEvent.FLIGHT_REJECTED, savedFlight, null, null, reason);
        log.warn("Flight ID: {} was rejected by ATC", id);
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm startFlight(String id) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (flight.getStatus() != FlightStatus.AUTHORIZED
                || flight.getAuthorizationStatus() != FlightAuthorizationStatus.APPROVED) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Flight must be in AUTHORIZED status and APPROVED by ATC before takeoff");
        }

        if (flight.getSailLevel() == SailLevel.CERTIFIED) {
            throw new BadRequestException(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED,
                    "finalGrc", flight.getFinalGrc() != null ? String.valueOf(flight.getFinalGrc()) : "8+");
        }

        if (flight.getActivationDeadline() != null && ZonedDateTime.now().isAfter(flight.getActivationDeadline())) {
            throw new BadRequestException(MessageCode.FLIGHT_AUTHORIZATION_EXPIRED,
                    "activationDeadline", flight.getActivationDeadline().toString());
        }

        ZonedDateTime effectiveStart = ZonedDateTime.now();
        Duration plannedDuration = (flight.getScheduledDeparture() != null
                && flight.getScheduledArrival() != null
                && flight.getScheduledArrival().isAfter(flight.getScheduledDeparture()))
                        ? Duration.between(flight.getScheduledDeparture(), flight.getScheduledArrival())
                        : Duration.ofMinutes(30);
        ZonedDateTime effectiveEnd = effectiveStart.plus(plannedDuration);
        boolean hasFeasibilityOverride = flight.getFeasibilityOverride() != null && !flight.getFeasibilityOverride().isBlank();
        boolean checkWeather = !hasFeasibilityOverride && !Boolean.TRUE.equals(flight.getSpecialOperation()) && weatherFeedReader != null && flight.getDepartureHubId() != null;
        boolean checkMission = flight.getExecutionId() != null && !flight.getExecutionId().isBlank() && missionClientService != null;
        SecurityContext callerContext = SecurityContextHolder.getContext();
        Optional<DroneBriefVm> droneOpt;
        Optional<TelemetryBriefVm> latestDroneTelemetryOpt;
        WeatherGoNoGoSnapshot liveWeather = null;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<Void> airspaceFuture = CompletableFuture.runAsync(withSecurityContextRunnable(callerContext,
                    () -> FlightAuthorizationSafetyGuard.validateAirspaceCompliance(airspaceClientService, flight, effectiveStart, effectiveEnd)), executor);
            CompletableFuture<Void> conflictFuture = CompletableFuture.runAsync(withSecurityContextRunnable(callerContext,
                    () -> FlightAuthorizationSafetyGuard.validateStrategicTrajectoryDeconfliction(trajectory4DChecker, flight)), executor);
            CompletableFuture<DegradedData<WeatherGoNoGoSnapshot>> weatherFuture = checkWeather
                    ? CompletableFuture.supplyAsync(withSecurityContext(callerContext, () -> weatherFeedReader.getWeatherGoNoGo(flight.getDepartureHubId())), executor)
                    : CompletableFuture.completedFuture(DegradedData.unavailable("weather-ais-redis"));
            CompletableFuture<Optional<String>> missionFuture = checkMission
                    ? CompletableFuture.supplyAsync(withSecurityContext(callerContext, () -> missionClientService.getExecutionStatus(flight.getExecutionId())), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<DroneBriefVm>> droneFuture = (droneClientService != null && flight.getDroneId() != null)
                    ? CompletableFuture.supplyAsync(withSecurityContext(callerContext, () -> droneClientService.getDroneById(flight.getDroneId())), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<TelemetryBriefVm>> telemetryFuture = (telemetryClientService != null && flight.getDroneId() != null && !flight.getDroneId().isBlank())
                    ? CompletableFuture.supplyAsync(withSecurityContext(callerContext, () -> telemetryClientService.getLatestDroneTelemetry(flight.getDroneId().trim())), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            joinUnchecked(airspaceFuture);
            joinUnchecked(conflictFuture);
            DegradedData<WeatherGoNoGoSnapshot> weatherData = joinUnchecked(weatherFuture);
            if (checkWeather) {
                logWeatherDegradation("startFlight", flight.getDepartureHubId(), weatherData);
            }
            if (weatherData != null && weatherData.isAvailable()) {
                liveWeather = weatherData.data();
                if ("NO_GO".equalsIgnoreCase(liveWeather.verdict())) {
                    throw new BadRequestException(MessageCode.FLIGHT_ACTIVATION_WEATHER_BLOCKED, "hubId", flight.getDepartureHubId(), "verdict", liveWeather.verdict());
                }
            }
            Optional<String> execStatusOpt = joinUnchecked(missionFuture);
            if (execStatusOpt.isPresent()) {
                String execStatus = execStatusOpt.get().trim().toLowerCase();
                if ("paused".equals(execStatus) || "aborted".equals(execStatus) || "failed".equals(execStatus)) {
                    throw new BadRequestException(MessageCode.MISSION_EXECUTION_PAUSED, "executionId", flight.getExecutionId(), "status", execStatus);
                }
            }
            droneOpt = joinUnchecked(droneFuture);
            latestDroneTelemetryOpt = joinUnchecked(telemetryFuture);
        }
        Flight prevFlight = null;
        if (flight.getDependsOnFlightId() != null && !flight.getDependsOnFlightId().isBlank()) {
            String prevFlightId = flight.getDependsOnFlightId().trim();
            prevFlight = flightRepository.findById(prevFlightId).orElse(null);
            if (prevFlight == null || prevFlight.getStatus() != FlightStatus.COMPLETED) {
                throw new BadRequestException(MessageCode.PREVIOUS_LEG_NOT_COMPLETED, "dependsOnFlightId", prevFlightId);
            }
        }

        int minTurnaroundMin = flight.getMinimumTurnaroundMinutes() != null ? flight.getMinimumTurnaroundMinutes() : 0;
        if (prevFlight != null && minTurnaroundMin > 0
                && Objects.equals(prevFlight.getDroneId(), flight.getDroneId())
                && prevFlight.getActualArrival() != null) {
            long elapsedMin = Math.max(0L,
                    Duration.between(prevFlight.getActualArrival(), ZonedDateTime.now()).toMinutes());
            if (elapsedMin < minTurnaroundMin) {
                throw new BadRequestException(MessageCode.TURNAROUND_TIME_NOT_ELAPSED,
                        "requiredMinutes", String.valueOf(minTurnaroundMin),
                        "elapsedMinutes", String.valueOf(elapsedMin));
            }
        }

        if (droneOpt.isPresent()) {
            DroneBriefVm drone = droneOpt.get();
            boolean blockedByOtherFlight = "in_flight".equalsIgnoreCase(drone.status())
                    && flightRepository.existsByDroneIdAndStatusInAndIdNot(
                            flight.getDroneId(),
                            List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED),
                            flight.getId());
            if (drone.status() != null && (blockedByOtherFlight
                    || "charging".equalsIgnoreCase(drone.status())
                    || "maintenance".equalsIgnoreCase(drone.status())
                    || "offline".equalsIgnoreCase(drone.status())
                    || "retired".equalsIgnoreCase(drone.status()))) {
                throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE,
                        java.util.Map.of(
                                "droneId", flight.getDroneId(),
                                "registrationNumber",
                                drone.registrationNumber() != null ? drone.registrationNumber() : flight.getDroneId()));
            }
            if (drone.currentHubId() != null && !drone.currentHubId().isBlank()
                    && flight.getDepartureHubId() != null && !flight.getDepartureHubId().isBlank()
                    && !drone.currentHubId().equals(flight.getDepartureHubId())) {
                throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                        "droneHubId", drone.currentHubId(),
                        "departureHubId", flight.getDepartureHubId());
            }

            boolean hasOverride = flight.getFeasibilityOverride() != null && !flight.getFeasibilityOverride().isBlank();
            if (!hasOverride && drone.currentBatteryPct() != null && drone.batteryCapacityWh() != null
                    && flight.getPlannedRoute() != null && flight.getPlannedRoute().coordinates() != null
                    && flight.getPlannedRoute().coordinates().size() >= 2) {
                validateLiveBatteryForTakeoff(flight, drone, liveWeather);
            }
        }

        validateExternalDroneAtDepartureHub(flight, latestDroneTelemetryOpt);

        Flight savedFlight = runFlightMutation(id, flight, target -> {
            if (target.getStatus() != FlightStatus.AUTHORIZED
                    || target.getAuthorizationStatus() != FlightAuthorizationStatus.APPROVED) {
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
            publishEvent(FlightLifecycleEvent.FLIGHT_STARTED, persisted, null, null, null);
            return persisted;
        });
        log.info("Flight ID: {} started (active)", id);
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm completeFlight(String id) {
        return completeFlight(id, null);
    }

    @Override
    public FlightVm completeFlight(String id, String landingHubId) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE, "Only active flights can be completed");
        }

        String trimmedLandingHub = (landingHubId != null && !landingHubId.isBlank()) ? landingHubId.trim() : null;
        TelemetryCompletionSnapshot snapshot = fetchTelemetryCompletionSnapshot(flight);
        Flight savedFlight = runFlightMutation(id, flight, target -> {
            if (target.getStatus() != FlightStatus.ACTIVE && target.getStatus() != FlightStatus.DIVERTED) {
                throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE, "Only active flights can be completed");
            }
            applyTelemetrySnapshot(target, snapshot);
            target.setStatus(FlightStatus.COMPLETED);
            target.setOperationalIntentState(OperationalIntentState.ENDED);
            target.setActualArrival(ZonedDateTime.now());
            if (trimmedLandingHub != null && Objects.equals(trimmedLandingHub, target.getDepartureHubId())
                    && !Objects.equals(trimmedLandingHub, target.getArrivalHubId())) {
                String updatedNotes = (target.getNotes() != null ? target.getNotes() + "\n" : "")
                        + "Completed return-to-home landing at departure hub";
                target.setNotes(updatedNotes);
            }
            Flight persisted = flightRepository.saveAndFlush(target);
            String effectiveLandingHubInTx = trimmedLandingHub != null ? trimmedLandingHub : persisted.getArrivalHubId();
            publishEvent(FlightLifecycleEvent.FLIGHT_COMPLETED, persisted, effectiveLandingHubInTx, null, null);
            publishConformanceResolved(persisted, "Flight completed at hub " + effectiveLandingHubInTx);
            return persisted;
        });
        String effectiveLandingHub = trimmedLandingHub != null ? trimmedLandingHub : savedFlight.getArrivalHubId();
        if (conformanceService != null) {
            conformanceService.clearContingencyCorridor(id);
        }
        log.info("Flight ID: {} completed successfully at hub={} (endingBatteryPct={})",
                id, effectiveLandingHub, savedFlight.getEndingBatteryPct());
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm abortFlight(String id, FlightAbortVm abortVm) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (flight.getStatus() == FlightStatus.COMPLETED || flight.getStatus() == FlightStatus.CANCELLED
                || flight.getStatus() == FlightStatus.EMERGENCY_LANDING) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Cannot abort a completed, cancelled, or already emergency landing flight");
        }

        boolean wasAirborneSnapshot = flight.getStatus() == FlightStatus.ACTIVE
                || flight.getStatus() == FlightStatus.DIVERTED;
        TelemetryCompletionSnapshot snapshot = wasAirborneSnapshot
                ? fetchTelemetryCompletionSnapshot(flight)
                : new TelemetryCompletionSnapshot(null, null);

        String trimmedReason = (abortVm != null && abortVm.reason() != null && !abortVm.reason().isBlank())
                ? abortVm.reason().trim()
                : null;

        Flight savedFlight = runFlightMutation(id, flight, target -> {
            if (target.getStatus() == FlightStatus.COMPLETED || target.getStatus() == FlightStatus.CANCELLED
                    || target.getStatus() == FlightStatus.EMERGENCY_LANDING) {
                throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                        "Cannot abort a completed, cancelled, or already emergency landing flight");
            }
            boolean airborneNow = target.getStatus() == FlightStatus.ACTIVE
                    || target.getStatus() == FlightStatus.DIVERTED;
            if (airborneNow) {
                applyTelemetrySnapshot(target, snapshot);
                target.setStatus(FlightStatus.EMERGENCY_LANDING);
                target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
                target.setActualArrival(ZonedDateTime.now());
            } else {
                target.setStatus(FlightStatus.CANCELLED);
                target.setOperationalIntentState(OperationalIntentState.ENDED);
            }
            if (trimmedReason != null) {
                String updatedNotes = (target.getNotes() != null ? target.getNotes() + "\n" : "") + "Aborted reason: "
                        + trimmedReason;
                target.setNotes(updatedNotes);
            }
            Flight persisted = flightRepository.saveAndFlush(target);
            String eventType = persisted.getStatus() == FlightStatus.EMERGENCY_LANDING
                    ? FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING
                    : FlightLifecycleEvent.FLIGHT_CANCELLED;
            publishEvent(eventType, persisted, null, null, trimmedReason);
            publishConformanceResolved(persisted, "Flight terminated (" + persisted.getStatus().getValue() + ")");
            return persisted;
        });
        if (conformanceService != null) {
            conformanceService.clearContingencyCorridor(id);
        }
        log.warn("Flight ID: {} was aborted / cancelled (status: {})", id, savedFlight.getStatus());
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm divertFlight(String id, String targetHubId, String reason) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Only active or diverted flights can be diverted");
        }

        String trimmedHubId = (targetHubId != null && !targetHubId.isBlank()) ? targetHubId.trim() : null;
        Optional<TelemetryBriefVm> latestTel = telemetryClientService != null
                ? telemetryClientService.getLatestFlightTelemetry(id)
                : Optional.empty();
        Optional<HubBriefVm> divertHubOpt = Optional.empty();
        if (trimmedHubId != null && hubClientService != null) {
            try {
                divertHubOpt = hubClientService.getHubById(trimmedHubId);
            } catch (Exception ex) {
                log.warn("Could not enrich diversion route coordinates for hub {}: {}", trimmedHubId, ex.getMessage());
            }
        }
        Optional<HubBriefVm> resolvedDivertHub = divertHubOpt;
        List<List<Double>> contingencyCorridor = new ArrayList<>();

        Flight savedFlight = runFlightMutation(id, flight, target -> {
            if (target.getStatus() != FlightStatus.ACTIVE && target.getStatus() != FlightStatus.DIVERTED) {
                throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                        "Only active or diverted flights can be diverted");
            }
            if (trimmedHubId != null) {
                target.setArrivalHubId(trimmedHubId);
                resolvedDivertHub.ifPresent(divertHub -> {
                    if (hasValidCoordinates(divertHub)) {
                        double cruiseAlt = target.getCruisingAltitudeM() != null && target.getCruisingAltitudeM() > 0
                                ? target.getCruisingAltitudeM()
                                : DEFAULT_CRUISING_ALT_AGL;
                        List<List<Double>> existingCoords = parseRouteCoordinates(target.getPlannedRoute());
                        Double fallbackLon = !existingCoords.isEmpty() && existingCoords.getFirst() != null
                                && existingCoords.getFirst().size() >= 2
                                        ? existingCoords.getFirst().get(0)
                                        : null;
                        Double fallbackLat = !existingCoords.isEmpty() && existingCoords.getFirst() != null
                                && existingCoords.getFirst().size() >= 2
                                        ? existingCoords.getFirst().get(1)
                                        : null;

                        Double curLat = latestTel.map(TelemetryBriefVm::latitude).orElse(fallbackLat);
                        Double curLon = latestTel.map(TelemetryBriefVm::longitude).orElse(fallbackLon);
                        double curAlt = latestTel.map(TelemetryBriefVm::getEffectiveAltitudeAgl).filter(a -> a > 0.0)
                                .orElse(cruiseAlt);
                        double safeDivertAlt = Math.max(curAlt, Math.max(cruiseAlt, 40.0));
                        double divertLat = divertHub.location().lat();
                        double divertLon = divertHub.location().lng();

                        if (curLat != null && curLon != null) {
                            contingencyCorridor.clear();
                            contingencyCorridor.addAll(buildTwoPhaseContingencyCorridor(
                                    curLat, curLon, safeDivertAlt, divertLat, divertLon));
                            target.setContingencyRoute(GeoJsonLineString.of(contingencyCorridor));
                        }
                    }
                });
            }
            target.setStatus(FlightStatus.DIVERTED);
            target.setConformanceStatus(ConformanceStatus.CONFORMANT);
            target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
            if (reason != null && !reason.isBlank()) {
                String updatedNotes = (target.getNotes() != null ? target.getNotes() + "\n" : "")
                        + "Diverted: " + reason.trim();
                target.setNotes(updatedNotes);
            }
            Flight persisted = flightRepository.saveAndFlush(target);
            publishEvent(FlightLifecycleEvent.FLIGHT_DIVERTED, persisted, persisted.getArrivalHubId(), null, reason);
            publishConformanceResolved(persisted, "Flight diverted along updated corridor");
            return persisted;
        });
        if (conformanceService != null && contingencyCorridor.size() >= 2) {
            conformanceService.recordContingencyCorridor(id, contingencyCorridor);
        }
        log.warn("Flight ID: {} diverted to hub {}", id, savedFlight.getArrivalHubId());
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm returnToHome(String id, String reason) {
        return returnToHome(id, reason, null);
    }

    @Override
    public FlightVm returnToHome(String id, String reason, List<List<Double>> explicitCorridor) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            return flightMapper.toVm(flight);
        }

        Optional<TelemetryBriefVm> latestTel = telemetryClientService != null
                ? telemetryClientService.getLatestFlightTelemetry(id)
                : Optional.empty();
        Optional<HubBriefVm> depHubOpt = Optional.empty();
        if (flight.getDepartureHubId() != null && !flight.getDepartureHubId().isBlank() && hubClientService != null) {
            try {
                depHubOpt = hubClientService.getHubById(flight.getDepartureHubId().trim());
            } catch (Exception ex) {
                log.debug("Could not fetch departure hub {} for RTH corridor: {}", flight.getDepartureHubId(),
                        ex.getMessage());
            }
        }
        Optional<HubBriefVm> resolvedDepHub = depHubOpt;
        List<List<Double>> rthCorridor = new ArrayList<>();

        Flight savedFlight = runFlightMutation(id, flight, target -> {
            if (target.getStatus() != FlightStatus.ACTIVE && target.getStatus() != FlightStatus.DIVERTED) {
                return target;
            }
            List<List<Double>> existingCoords = parseRouteCoordinates(target.getPlannedRoute());
            double baseCruiseAlt = target.getCruisingAltitudeM() != null && target.getCruisingAltitudeM() > 0
                    ? target.getCruisingAltitudeM()
                    : DEFAULT_CRUISING_ALT_AGL;

            rthCorridor.clear();
            if (explicitCorridor != null && explicitCorridor.size() >= 2) {
                for (List<Double> pt : explicitCorridor) {
                    if (pt != null && pt.size() >= 2 && pt.get(0) != null && pt.get(1) != null) {
                        double ptAlt = (pt.size() >= 3 && pt.get(2) != null) ? pt.get(2) : baseCruiseAlt;
                        rthCorridor.add(List.of(pt.get(0), pt.get(1), ptAlt));
                    }
                }
                if (rthCorridor.size() >= 2 && rthCorridor.getLast().get(2) > 2.0) {
                    List<Double> lastPt = rthCorridor.getLast();
                    List<Double> prevPt = rthCorridor.get(rthCorridor.size() - 2);
                    double lastAlt = lastPt.get(2);
                    double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, lastAlt);
                    double horizM = haversineMeters(prevPt.get(1), prevPt.get(0), lastPt.get(1), lastPt.get(0));
                    if (horizM >= MIN_SLANT_LEG_DISTANCE_M && lastAlt > hSafe + 0.5) {
                        double desiredSlantM = (lastAlt - hSafe) / SLANT_CLIMB_GRADIENT;
                        rthCorridor.removeLast();
                        if (horizM > desiredSlantM + 5.0) {
                            double fracFromDest = desiredSlantM / horizM;
                            double todLon = roundCoord(lastPt.get(0) + fracFromDest * (prevPt.get(0) - lastPt.get(0)));
                            double todLat = roundCoord(lastPt.get(1) + fracFromDest * (prevPt.get(1) - lastPt.get(1)));
                            if (haversineMeters(prevPt.get(1), prevPt.get(0), todLat, todLon) > 2.0) {
                                rthCorridor.add(List.of(todLon, todLat, lastAlt));
                            }
                        }
                    }
                    rthCorridor.add(List.of(lastPt.get(0), lastPt.get(1), hSafe));
                    rthCorridor.add(List.of(lastPt.get(0), lastPt.get(1), 0.0));
                }
            }

            if (rthCorridor.size() < 2) {
                rthCorridor.clear();
                Double depLat = null;
                Double depLon = null;
                if (resolvedDepHub.isPresent() && hasValidCoordinates(resolvedDepHub.get())) {
                    depLat = resolvedDepHub.get().location().lat();
                    depLon = resolvedDepHub.get().location().lng();
                } else if (!existingCoords.isEmpty() && existingCoords.getFirst().size() >= 2) {
                    depLon = existingCoords.getFirst().get(0);
                    depLat = existingCoords.getFirst().get(1);
                }

                Double curLat = latestTel.map(TelemetryBriefVm::latitude).orElse(depLat);
                Double curLon = latestTel.map(TelemetryBriefVm::longitude).orElse(depLon);
                double curAlt = latestTel.map(TelemetryBriefVm::getEffectiveAltitudeAgl).filter(a -> a > 0.0)
                        .orElse(baseCruiseAlt);
                double safeRtlAlt = Math.max(curAlt, Math.max(baseCruiseAlt, 40.0));

                if (depLat != null && depLon != null && curLat != null && curLon != null) {
                    rthCorridor.addAll(buildBacktrackRthCorridor(
                            existingCoords, curLat, curLon, curAlt, safeRtlAlt, depLat, depLon));
                }
            }
            if (rthCorridor.size() >= 2) {
                target.setContingencyRoute(GeoJsonLineString.of(rthCorridor));
            }
            target.setStatus(FlightStatus.DIVERTED);
            target.setConformanceStatus(ConformanceStatus.CONFORMANT);
            target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
            if (reason != null && !reason.isBlank()) {
                String updatedNotes = (target.getNotes() != null ? target.getNotes() + "\n" : "")
                        + "RTH initiated: " + reason.trim();
                target.setNotes(updatedNotes);
            }
            Flight persisted = flightRepository.saveAndFlush(target);
            publishEvent(FlightLifecycleEvent.FLIGHT_DIVERTED, persisted, persisted.getDepartureHubId(), null,
                    reason != null ? reason : "Return-to-home command initiated");
            publishConformanceResolved(persisted, "Flight executing authorized RTH corridor to departure hub");
            return persisted;
        });
        if (conformanceService != null && rthCorridor.size() >= 2) {
            conformanceService.recordContingencyCorridor(id, rthCorridor);
        }
        log.info("Flight ID: {} transitioned to RTH corridor toward departure hub {}", id,
                savedFlight.getDepartureHubId());
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightContingencyActionVm executeReturnToHome(String id, FlightRthPostVm request) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Only active or diverted flights can initiate return-to-home");
        }

        boolean allowSafeFallback = request == null || request.isSafeFallbackAllowed();
        String reason = request != null && request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim()
                : "Operator initiated standards-compliant RTH";
        String declaredProcedure = flight.getLostC2LinkProcedure() != null
                ? flight.getLostC2LinkProcedure().getValue()
                : null;

        Optional<TelemetryBriefVm> latestTelOpt = resolveLiveTelemetry(flight);
        Optional<DroneBriefVm> droneOpt = resolveDroneBrief(flight.getDroneId());
        Optional<HubBriefVm> depHubOpt = resolveHubBrief(flight.getDepartureHubId());
        List<List<Double>> plannedCoords = parseRouteCoordinates(flight.getPlannedRoute());

        double baseCruiseAlt = flight.getCruisingAltitudeM() != null && flight.getCruisingAltitudeM() > 0
                ? flight.getCruisingAltitudeM()
                : DEFAULT_CRUISING_ALT_AGL;
        double speedMps = droneOpt.map(DroneBriefVm::cruiseSpeedMs)
                .filter(s -> s != null && s > 0.5)
                .orElse(FeasibilityConfig.DEFAULT_CRUISE_SPEED_MS);
        Double windSpeedMs = resolveHubWindSpeedMs(flight.getDepartureHubId());

        Double depLat = depHubOpt.filter(this::hasValidCoordinates).map(h -> h.location().lat()).orElse(null);
        Double depLon = depHubOpt.filter(this::hasValidCoordinates).map(h -> h.location().lng()).orElse(null);
        if ((depLat == null || depLon == null) && !plannedCoords.isEmpty() && plannedCoords.getFirst().size() >= 2) {
            depLon = plannedCoords.getFirst().get(0);
            depLat = plannedCoords.getFirst().get(1);
        }

        Double curLat = latestTelOpt.map(TelemetryBriefVm::latitude).orElse(depLat);
        Double curLon = latestTelOpt.map(TelemetryBriefVm::longitude).orElse(depLon);
        double curAlt = latestTelOpt.map(TelemetryBriefVm::getEffectiveAltitudeAgl)
                .filter(a -> a != null && a > 0.0)
                .orElse(baseCruiseAlt);
        double safeRtlAlt = Math.max(curAlt, Math.max(baseCruiseAlt, 40.0));
        ZonedDateTime now = ZonedDateTime.now();

        String depHubCode = depHubOpt
                .map(h -> h.code() != null && !h.code().isBlank() ? h.code() : h.name())
                .orElse(flight.getDepartureHubId() != null ? flight.getDepartureHubId() : "HOME");

        List<List<Double>> selectedCorridor = null;
        double selectedCorridorDistM = 0.0;
        String selectedRouteMode = "backtrack";
        boolean rthAirspaceVerified = false;
        boolean reroutedFromBacktrack = false;
        String airspaceBlockedZones = null;
        FlightContingencyPlanner.EnergyCheck energyCheck = new FlightContingencyPlanner.EnergyCheck(true, null, null, null);

        if (depLat != null && depLon != null && curLat != null && curLon != null) {
            FlightContingencyPlanner.PlannedCorridor primary = FlightContingencyPlanner.buildBacktrackRthCorridor(
                    plannedCoords, curLat, curLon, curAlt, safeRtlAlt, depLat, depLon);
            double primaryDistM = FlightContingencyPlanner.calculateCorridorDistanceMeters(primary.coordinates());
            AirspaceEval primaryAirspace = evaluateCorridorAirspace(
                    primary.coordinates(), primaryDistM, safeRtlAlt, now, speedMps);
            if (primaryAirspace.clear()) {
                selectedCorridor = primary.coordinates();
                selectedCorridorDistM = primaryDistM;
                selectedRouteMode = primary.backtracked() ? "backtrack" : "direct";
                rthAirspaceVerified = primaryAirspace.verified();
            } else {
                airspaceBlockedZones = primaryAirspace.blockingZones();
                if (primary.backtracked()) {
                    List<List<Double>> directCorridor = FlightContingencyPlanner.buildTwoPhaseContingencyCorridor(
                            curLat, curLon, safeRtlAlt, depLat, depLon);
                    double directDistM = FlightContingencyPlanner.calculateCorridorDistanceMeters(directCorridor);
                    AirspaceEval directAirspace = evaluateCorridorAirspace(
                            directCorridor, directDistM, safeRtlAlt, now, speedMps);
                    if (directAirspace.clear()) {
                        selectedCorridor = directCorridor;
                        selectedCorridorDistM = directDistM;
                        selectedRouteMode = "direct";
                        rthAirspaceVerified = directAirspace.verified();
                        reroutedFromBacktrack = true;
                    }
                }
            }

            if (selectedCorridor != null) {
                energyCheck = FlightContingencyPlanner.evaluateContingencyEnergy(
                        energyModelService, flight, droneOpt.orElse(null), latestTelOpt.orElse(null),
                        selectedCorridorDistM, windSpeedMs);
            }
        }

        if (selectedCorridor != null && energyCheck.feasible()) {
            DeconflictionResult deconflicted = deconflictCorridorVertically(
                    flight, selectedCorridor, selectedCorridorDistM, safeRtlAlt, droneOpt.orElse(null), now, speedMps);
            List<List<Double>> finalCorridor = deconflicted.corridor();
            double effectiveCruiseAlt = Math.max(40.0, safeRtlAlt + deconflicted.altitudeOffsetM());
            String note = "RTH (" + selectedRouteMode
                    + (Math.abs(deconflicted.altitudeOffsetM()) >= 0.1
                            ? ", altOffset=" + FlightContingencyPlanner.formatSignedOffset(deconflicted.altitudeOffsetM()) + "m"
                            : "")
                    + "): " + reason;

            Flight savedFlight = persistContingencyCorridor(
                    id, flight, null, finalCorridor, note, flight.getDepartureHubId(), reason);

            String cmdPayload = FlightContingencyPlanner.serializeContingencyCommandPayload(
                    "flight-rth",
                    "backtrack".equals(selectedRouteMode) ? "BACKTRACK" : "DIRECT",
                    flight.getDepartureHubId(),
                    depLat,
                    depLon,
                    effectiveCruiseAlt,
                    deconflicted.altitudeOffsetM(),
                    finalCorridor,
                    reason);
            boolean dispatched = dispatchContingencyCommand(flight, "rtl", cmdPayload);

            String marginText = FlightContingencyPlanner.formatSignedMargin(energyCheck.marginPct());
            LocalizedMessageVm msg;
            if (reroutedFromBacktrack) {
                String def = "Planned return segment blocked by dynamic airspace; executing direct 2-phase RTH to "
                        + depHubCode + " (battery margin " + marginText + "%)";
                msg = new LocalizedMessageVm(
                        "CONTINGENCY_RTH_DIRECT_AIRSPACE_REROUTE",
                        Map.of("hub", depHubCode, "margin", marginText),
                        def);
            } else if ("backtrack".equals(selectedRouteMode) && Math.abs(deconflicted.altitudeOffsetM()) >= 0.1) {
                String offsetText = FlightContingencyPlanner.formatSignedOffset(deconflicted.altitudeOffsetM());
                String def = "Return-to-Home active along planned corridor toward " + depHubCode
                        + " with " + offsetText + "m vertical separation (battery margin " + marginText + "%)";
                msg = new LocalizedMessageVm(
                        "CONTINGENCY_RTH_BACKTRACK_DECONFLICTED",
                        Map.of("hub", depHubCode, "offset", offsetText, "margin", marginText),
                        def);
            } else if ("backtrack".equals(selectedRouteMode)) {
                String def = "Return-to-Home active along approved planned corridor toward " + depHubCode
                        + " (battery margin " + marginText + "%)";
                msg = new LocalizedMessageVm(
                        "CONTINGENCY_RTH_BACKTRACK",
                        Map.of("hub", depHubCode, "margin", marginText),
                        def);
            } else {
                String def = "Executing 2-phase Return-to-Home corridor toward " + depHubCode
                        + " (battery margin " + marginText + "%)";
                msg = new LocalizedMessageVm(
                        "CONTINGENCY_RTH_DIRECT",
                        Map.of("hub", depHubCode, "margin", marginText),
                        def);
            }

            return new FlightContingencyActionVm(
                    flightMapper.toVm(savedFlight),
                    "rth",
                    selectedRouteMode,
                    flight.getDepartureHubId(),
                    depHubCode,
                    rthAirspaceVerified,
                    deconflicted.clear(),
                    deconflicted.altitudeOffsetM(),
                    energyCheck.marginPct(),
                    declaredProcedure,
                    dispatched,
                    msg.defaultMessage(),
                    msg);
        }

        boolean blockedByAirspace = selectedCorridor == null && airspaceBlockedZones != null;
        if (!allowSafeFallback) {
            if (blockedByAirspace) {
                throw new BadRequestException(MessageCode.AIRSPACE_VIOLATION, "zones", airspaceBlockedZones);
            }
            throw new BadRequestException(MessageCode.INSUFFICIENT_BATTERY_FOR_FLIGHT,
                    "required", energyCheck.requiredPct() != null ? String.valueOf(energyCheck.requiredPct()) : "N/A",
                    "available", energyCheck.liveBatteryPct() != null ? String.valueOf(energyCheck.liveBatteryPct()) : "N/A");
        }

        if (curLat != null && curLon != null) {
            Optional<AlternateHubCandidate> altOpt = findSafeAlternateHub(
                    flight, flight.getDepartureHubId(), curLat, curLon, safeRtlAlt,
                    droneOpt.orElse(null), latestTelOpt.orElse(null), now, speedMps);
            if (altOpt.isPresent()) {
                AlternateHubCandidate alt = altOpt.get();
                HubBriefVm altHub = alt.hub();
                String altCode = altHub.code() != null && !altHub.code().isBlank() ? altHub.code() : altHub.name();
                DeconflictionResult deconflicted = deconflictCorridorVertically(
                        flight, alt.corridor(), alt.corridorDistanceM(), safeRtlAlt, droneOpt.orElse(null), now, speedMps);
                List<List<Double>> finalCorridor = deconflicted.corridor();
                double effectiveCruiseAlt = Math.max(40.0, safeRtlAlt + deconflicted.altitudeOffsetM());
                String fallbackCause = blockedByAirspace
                        ? "RTH airspace blocked (" + airspaceBlockedZones + ")"
                        : "Insufficient battery for RTH to departure hub";
                String note = "RTH safe fallback -> DIVERT to " + altCode + " (" + fallbackCause + "): " + reason;

                Flight savedFlight = persistContingencyCorridor(
                        id, flight, altHub.id(), finalCorridor, note, altHub.id(), note);

                String cmdPayload = FlightContingencyPlanner.serializeContingencyCommandPayload(
                        "flight-rth-fallback",
                        "DIVERT",
                        altHub.id(),
                        altHub.location().lat(),
                        altHub.location().lng(),
                        effectiveCruiseAlt,
                        deconflicted.altitudeOffsetM(),
                        finalCorridor,
                        fallbackCause);
                boolean dispatched = dispatchContingencyCommand(flight, "goto", cmdPayload);

                String marginText = FlightContingencyPlanner.formatSignedMargin(alt.energy().marginPct());
                LocalizedMessageVm msg = blockedByAirspace
                        ? new LocalizedMessageVm(
                                "CONTINGENCY_RTH_FALLBACK_DIVERT_AIRSPACE",
                                Map.of("zones", airspaceBlockedZones, "hub", altCode, "margin", marginText),
                                "Return-to-Home blocked by dynamic airspace (" + airspaceBlockedZones
                                        + "); automatically diverted to alternate vertiport " + altCode
                                        + " (battery margin " + marginText + "%)")
                        : new LocalizedMessageVm(
                                "CONTINGENCY_RTH_FALLBACK_DIVERT_BATTERY",
                                Map.of("hub", altCode, "margin", marginText),
                                "Insufficient battery to reach departure hub; automatically diverted to nearer vertiport "
                                        + altCode + " (battery margin " + marginText + "%)");

                return new FlightContingencyActionVm(
                        flightMapper.toVm(savedFlight),
                        "divert",
                        "divert",
                        altHub.id(),
                        altCode,
                        alt.airspaceVerified(),
                        deconflicted.clear(),
                        deconflicted.altitudeOffsetM(),
                        alt.energy().marginPct(),
                        declaredProcedure,
                        dispatched,
                        msg.defaultMessage(),
                        msg);
            }
        }

        List<List<Double>> landCorridor = (curLat != null && curLon != null)
                ? List.of(
                        List.of(curLon, curLat, curAlt),
                        List.of(curLon, curLat, 0.0))
                : List.of();
        String landReason = blockedByAirspace
                ? "dynamic airspace restriction (" + airspaceBlockedZones + ")"
                : "insufficient battery for return or diversion";
        String note = "RTH safe fallback -> LAND (" + landReason + "): " + reason;
        Flight savedFlight = persistContingencyCorridor(
                id, flight, null, landCorridor, note, null, note);
        String cmdPayload = FlightContingencyPlanner.serializeContingencyCommandPayload(
                "flight-rth-fallback", "LAND", null, curLat, curLon, curAlt, 0.0, landCorridor, landReason);
        boolean dispatched = dispatchContingencyCommand(flight, "land", cmdPayload);
        LocalizedMessageVm msg = new LocalizedMessageVm(
                "CONTINGENCY_RTH_FALLBACK_LAND",
                Map.of("reason", landReason),
                "No safe return or alternate vertiport reachable (" + landReason
                        + "); executing controlled immediate landing");

        return new FlightContingencyActionVm(
                flightMapper.toVm(savedFlight),
                "land",
                "land",
                null,
                null,
                false,
                true,
                0.0,
                energyCheck.marginPct(),
                declaredProcedure,
                dispatched,
                msg.defaultMessage(),
                msg);
    }

    @Override
    public FlightContingencyActionVm executeDivert(String id, FlightDivertPostVm request) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Only active or diverted flights can be diverted");
        }
        String targetHubId = request.targetHubId().trim();
        HubBriefVm targetHub = resolveHubBrief(targetHubId)
                .filter(this::hasValidCoordinates)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", targetHubId));

        String reason = request.reason() != null && !request.reason().isBlank()
                ? request.reason().trim()
                : "Operator initiated alternate-hub diversion";
        String declaredProcedure = flight.getLostC2LinkProcedure() != null
                ? flight.getLostC2LinkProcedure().getValue()
                : null;

        Optional<TelemetryBriefVm> latestTelOpt = resolveLiveTelemetry(flight);
        Optional<DroneBriefVm> droneOpt = resolveDroneBrief(flight.getDroneId());
        List<List<Double>> plannedCoords = parseRouteCoordinates(flight.getPlannedRoute());

        double baseCruiseAlt = flight.getCruisingAltitudeM() != null && flight.getCruisingAltitudeM() > 0
                ? flight.getCruisingAltitudeM()
                : DEFAULT_CRUISING_ALT_AGL;
        double speedMps = droneOpt.map(DroneBriefVm::cruiseSpeedMs)
                .filter(s -> s != null && s > 0.5)
                .orElse(FeasibilityConfig.DEFAULT_CRUISE_SPEED_MS);
        Double windSpeedMs = resolveHubWindSpeedMs(targetHubId);

        Double fallbackLon = !plannedCoords.isEmpty() && plannedCoords.getFirst().size() >= 2
                ? plannedCoords.getFirst().get(0)
                : targetHub.location().lng();
        Double fallbackLat = !plannedCoords.isEmpty() && plannedCoords.getFirst().size() >= 2
                ? plannedCoords.getFirst().get(1)
                : targetHub.location().lat();
        double curLat = latestTelOpt.map(TelemetryBriefVm::latitude).orElse(fallbackLat);
        double curLon = latestTelOpt.map(TelemetryBriefVm::longitude).orElse(fallbackLon);
        double curAlt = latestTelOpt.map(TelemetryBriefVm::getEffectiveAltitudeAgl)
                .filter(a -> a != null && a > 0.0)
                .orElse(baseCruiseAlt);
        double safeDivertAlt = Math.max(curAlt, Math.max(baseCruiseAlt, 40.0));
        ZonedDateTime now = ZonedDateTime.now();

        List<List<Double>> corridor = FlightContingencyPlanner.buildTwoPhaseContingencyCorridor(
                curLat, curLon, safeDivertAlt, targetHub.location().lat(), targetHub.location().lng());
        double distM = FlightContingencyPlanner.calculateCorridorDistanceMeters(corridor);
        AirspaceEval airspaceEval = evaluateCorridorAirspace(corridor, distM, safeDivertAlt, now, speedMps);
        if (!airspaceEval.clear()) {
            throw new BadRequestException(MessageCode.AIRSPACE_VIOLATION, "zones", airspaceEval.blockingZones());
        }

        FlightContingencyPlanner.EnergyCheck energyCheck = FlightContingencyPlanner.evaluateContingencyEnergy(
                energyModelService, flight, droneOpt.orElse(null), latestTelOpt.orElse(null), distM, windSpeedMs);
        if (!energyCheck.feasible()) {
            throw new BadRequestException(MessageCode.INSUFFICIENT_BATTERY_FOR_FLIGHT,
                    "required", energyCheck.requiredPct() != null ? String.valueOf(energyCheck.requiredPct()) : "N/A",
                    "available", energyCheck.liveBatteryPct() != null ? String.valueOf(energyCheck.liveBatteryPct()) : "N/A");
        }

        DeconflictionResult deconflicted = deconflictCorridorVertically(
                flight, corridor, distM, safeDivertAlt, droneOpt.orElse(null), now, speedMps);
        List<List<Double>> finalCorridor = deconflicted.corridor();
        double effectiveCruiseAlt = Math.max(40.0, safeDivertAlt + deconflicted.altitudeOffsetM());
        String hubCode = targetHub.code() != null && !targetHub.code().isBlank() ? targetHub.code() : targetHub.name();
        String note = "Diverted to " + hubCode + ": " + reason;

        Flight savedFlight = persistContingencyCorridor(
                id, flight, targetHubId, finalCorridor, note, targetHubId, reason);

        String cmdPayload = FlightContingencyPlanner.serializeContingencyCommandPayload(
                "flight-divert",
                "DIVERT",
                targetHubId,
                targetHub.location().lat(),
                targetHub.location().lng(),
                effectiveCruiseAlt,
                deconflicted.altitudeOffsetM(),
                finalCorridor,
                reason);
        boolean dispatched = dispatchContingencyCommand(flight, "goto", cmdPayload);

        String marginText = FlightContingencyPlanner.formatSignedMargin(energyCheck.marginPct());
        LocalizedMessageVm msg;
        if (Math.abs(deconflicted.altitudeOffsetM()) >= 0.1) {
            String offsetText = FlightContingencyPlanner.formatSignedOffset(deconflicted.altitudeOffsetM());
            msg = new LocalizedMessageVm(
                    "CONTINGENCY_DIVERT_DECONFLICTED",
                    Map.of("hub", hubCode, "offset", offsetText, "margin", marginText),
                    "Diversion corridor active toward vertiport " + hubCode + " with " + offsetText
                            + "m vertical separation (battery margin " + marginText + "%)");
        } else {
            msg = new LocalizedMessageVm(
                    "CONTINGENCY_DIVERT_EXECUTED",
                    Map.of("hub", hubCode, "margin", marginText),
                    "Diversion corridor verified clear and active toward vertiport " + hubCode
                            + " (battery margin " + marginText + "%)");
        }

        return new FlightContingencyActionVm(
                flightMapper.toVm(savedFlight),
                "divert",
                "divert",
                targetHubId,
                hubCode,
                airspaceEval.verified(),
                deconflicted.clear(),
                deconflicted.altitudeOffsetM(),
                energyCheck.marginPct(),
                declaredProcedure,
                dispatched,
                msg.defaultMessage(),
                msg);
    }

    @Override
    public FlightVm resumePlannedRoute(String id) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (flight.getStatus() != FlightStatus.DIVERTED) {
            return flightMapper.toVm(flight);
        }

        Optional<HubBriefVm> depHubOpt = Optional.empty();
        if (flight.getDepartureHubId() != null && !flight.getDepartureHubId().isBlank() && hubClientService != null) {
            try {
                depHubOpt = hubClientService.getHubById(flight.getDepartureHubId().trim());
            } catch (Exception ex) {
                log.debug("Could not fetch departure hub {} on RESUME: {}", flight.getDepartureHubId(),
                        ex.getMessage());
            }
        }
        Optional<HubBriefVm> arrHubOpt = Optional.empty();
        if (flight.getArrivalHubId() != null && !flight.getArrivalHubId().isBlank() && hubClientService != null) {
            try {
                arrHubOpt = hubClientService.getHubById(flight.getArrivalHubId().trim());
            } catch (Exception ex) {
                log.debug("Could not fetch arrival hub {} on RESUME: {}", flight.getArrivalHubId(), ex.getMessage());
            }
        }
        Optional<HubBriefVm> resolvedDepHub = depHubOpt;
        Optional<HubBriefVm> resolvedArrHub = arrHubOpt;

        Flight savedFlight = runFlightMutation(id, flight, target -> {
            if (target.getStatus() != FlightStatus.DIVERTED) {
                return target;
            }
            List<List<Double>> existingCoords = parseRouteCoordinates(target.getPlannedRoute());
            if (existingCoords.size() < 2) {
                List<FlightWaypointVm> wps = target.getWaypoints() != null && flightMapper != null
                        ? flightMapper.toWaypointVms(target.getWaypoints())
                        : List.of();
                List<List<Double>> rebuilt = anchorWaypointsWithHubs(
                        wps != null ? wps : List.of(),
                        resolvedDepHub.orElse(null),
                        resolvedArrHub.orElse(null),
                        target.getCruisingAltitudeM());
                if (rebuilt.size() >= 2) {
                    target.setPlannedRoute(GeoJsonLineString.of(rebuilt));
                }
            }
            target.setStatus(FlightStatus.ACTIVE);
            target.setConformanceStatus(ConformanceStatus.CONFORMANT);
            target.setOperationalIntentState(OperationalIntentState.ACTIVATED);
            target.setContingencyRoute(null);
            Flight persisted = flightRepository.saveAndFlush(target);
            publishConformanceResolved(persisted, "Flight resumed planned corridor");
            return persisted;
        });
        if (conformanceService != null) {
            conformanceService.clearContingencyCorridor(id);
        }
        log.info("Flight ID: {} resumed ACTIVE planned trajectory", id);
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm updateActiveCruisingAltitude(String id, double targetAltitudeM) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            return flightMapper.toVm(flight);
        }

        double clampedAlt = Math.max(10.0, Math.min(500.0, targetAltitudeM));
        Flight savedFlight = runFlightMutation(id, flight, target -> {
            if (target.getStatus() != FlightStatus.ACTIVE && target.getStatus() != FlightStatus.DIVERTED) {
                return target;
            }
            target.setCruisingAltitudeM(clampedAlt);
            List<List<Double>> existingCoords = parseRouteCoordinates(target.getPlannedRoute());
            if (!existingCoords.isEmpty()) {
                int n = existingCoords.size();
                boolean hasTwoPhaseDep = n >= 4
                        && existingCoords.get(0) != null && existingCoords.get(0).size() >= 3
                        && existingCoords.get(1) != null && existingCoords.get(1).size() >= 3
                        && existingCoords.get(2) != null && existingCoords.get(2).size() >= 3
                        && existingCoords.get(0).get(2) != null && existingCoords.get(0).get(2) <= 1.0
                        && existingCoords.get(1).get(2) != null
                        && Math.abs(existingCoords.get(1).get(2) - TAKEOFF_SAFE_CLEARANCE_M) <= 0.5
                        && existingCoords.get(2).get(2) != null
                        && existingCoords.get(2).get(2) > TAKEOFF_SAFE_CLEARANCE_M + 0.5
                        && haversineMeters(
                                existingCoords.get(0).get(1), existingCoords.get(0).get(0),
                                existingCoords.get(1).get(1), existingCoords.get(1).get(0)) <= 2.0;
                boolean hasTwoPhaseArr = n >= 4
                        && existingCoords.get(n - 1) != null && existingCoords.get(n - 1).size() >= 3
                        && existingCoords.get(n - 2) != null && existingCoords.get(n - 2).size() >= 3
                        && existingCoords.get(n - 3) != null && existingCoords.get(n - 3).size() >= 3
                        && existingCoords.get(n - 1).get(2) != null && existingCoords.get(n - 1).get(2) <= 1.0
                        && existingCoords.get(n - 2).get(2) != null
                        && Math.abs(existingCoords.get(n - 2).get(2) - TAKEOFF_SAFE_CLEARANCE_M) <= 0.5
                        && existingCoords.get(n - 3).get(2) != null
                        && existingCoords.get(n - 3).get(2) > TAKEOFF_SAFE_CLEARANCE_M + 0.5
                        && haversineMeters(
                                existingCoords.get(n - 1).get(1), existingCoords.get(n - 1).get(0),
                                existingCoords.get(n - 2).get(1), existingCoords.get(n - 2).get(0)) <= 2.0;

                List<List<Double>> updatedCoords = new ArrayList<>(n);
                for (int idx = 0; idx < n; idx++) {
                    List<Double> coord = existingCoords.get(idx);
                    if (coord != null && coord.size() >= 2) {
                        double lon = coord.get(0);
                        double lat = coord.get(1);
                        double z = coord.size() >= 3 && coord.get(2) != null ? coord.get(2) : clampedAlt;
                        double updatedZ;
                        if (z <= 1.0) {
                            updatedZ = z;
                        } else if ((idx == 1 && hasTwoPhaseDep) || (idx == n - 2 && hasTwoPhaseArr)) {
                            updatedZ = Math.min(TAKEOFF_SAFE_CLEARANCE_M, clampedAlt);
                        } else {
                            updatedZ = clampedAlt;
                        }
                        updatedCoords.add(List.of(lon, lat, updatedZ));
                    }
                }
                if (updatedCoords.size() >= 2) {
                    target.setPlannedRoute(GeoJsonLineString.of(updatedCoords));
                }
            }
            target.setConformanceStatus(ConformanceStatus.CONFORMANT);
            Flight persisted = flightRepository.saveAndFlush(target);
            publishConformanceResolved(persisted, "Cruising altitude updated via C2 SET_ALTITUDE");
            return persisted;
        });
        log.info("Flight ID: {} cruising altitude updated to {}m via C2 SET_ALTITUDE", id, clampedAlt);
        return flightMapper.toVm(savedFlight);
    }

    @Override
    public FlightVm tacticalGoto(String id, double targetLat, double targetLon, Double targetAltM) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            return flightMapper.toVm(flight);
        }

        Optional<TelemetryBriefVm> latestTel = telemetryClientService != null
                ? telemetryClientService.getLatestFlightTelemetry(id)
                : Optional.empty();

        List<List<Double>> gotoCorridor = new ArrayList<>(2);
        Flight savedFlight = runFlightMutation(id, flight, target -> {
            if (target.getStatus() != FlightStatus.ACTIVE && target.getStatus() != FlightStatus.DIVERTED) {
                return target;
            }
            double cruiseAlt = target.getCruisingAltitudeM() != null && target.getCruisingAltitudeM() > 0
                    ? target.getCruisingAltitudeM()
                    : DEFAULT_CRUISING_ALT_AGL;
            double gotoAlt = targetAltM != null && targetAltM > 0 ? targetAltM : cruiseAlt;
            double curAlt = latestTel.map(TelemetryBriefVm::getEffectiveAltitudeAgl)
                    .filter(a -> a > 0.0)
                    .orElse(gotoAlt);
            Double curLat = latestTel.map(TelemetryBriefVm::latitude).orElse(null);
            Double curLon = latestTel.map(TelemetryBriefVm::longitude).orElse(null);
            gotoCorridor.clear();
            if (curLat != null && curLon != null) {
                gotoCorridor.add(List.of(curLon, curLat, curAlt));
                gotoCorridor.add(List.of(targetLon, targetLat, gotoAlt));
                target.setContingencyRoute(GeoJsonLineString.of(gotoCorridor));
            }
            target.setStatus(FlightStatus.DIVERTED);
            target.setConformanceStatus(ConformanceStatus.CONFORMANT);
            target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
            return flightRepository.saveAndFlush(target);
        });
        if (conformanceService != null && gotoCorridor.size() >= 2) {
            conformanceService.recordContingencyCorridor(id, gotoCorridor);
        }
        log.info("Flight ID: {} transitioned to DIVERTED for tactical GOTO [{}, {}] while preserving plannedRoute",
                id, targetLat, targetLon);
        return flightMapper.toVm(savedFlight);
    }

    private record AirspaceEval(boolean clear, boolean verified, String blockingZones) {
    }

    private record DeconflictionResult(List<List<Double>> corridor, boolean clear, double altitudeOffsetM) {
    }

    private record AlternateHubCandidate(
            HubBriefVm hub,
            List<List<Double>> corridor,
            double corridorDistanceM,
            FlightContingencyPlanner.EnergyCheck energy,
            boolean airspaceVerified) {
    }

    private Optional<TelemetryBriefVm> resolveLiveTelemetry(Flight flight) {
        if (telemetryClientService == null || flight == null) {
            return Optional.empty();
        }
        Optional<TelemetryBriefVm> byFlight = telemetryClientService.getLatestFlightTelemetry(flight.getId());
        if (byFlight.isPresent()) {
            return byFlight;
        }
        if (flight.getDroneId() != null && !flight.getDroneId().isBlank()) {
            return telemetryClientService.getLatestDroneTelemetry(flight.getDroneId().trim());
        }
        return Optional.empty();
    }

    private Optional<DroneBriefVm> resolveDroneBrief(String droneId) {
        if (droneClientService == null || droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        try {
            return droneClientService.getDroneById(droneId.trim());
        } catch (Exception ex) {
            log.debug("Could not fetch drone {} for contingency planning: {}", droneId, ex.getMessage());
            return Optional.empty();
        }
    }

    private Optional<HubBriefVm> resolveHubBrief(String hubId) {
        if (hubClientService == null || hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }
        try {
            return hubClientService.getHubById(hubId.trim());
        } catch (Exception ex) {
            log.debug("Could not fetch hub {} for contingency planning: {}", hubId, ex.getMessage());
            return Optional.empty();
        }
    }

    private Double resolveHubWindSpeedMs(String hubId) {
        if (weatherFeedReader == null || hubId == null || hubId.isBlank()) {
            return null;
        }
        try {
            DegradedData<WeatherGoNoGoSnapshot> weatherData = weatherFeedReader.getWeatherGoNoGo(hubId.trim());
            logWeatherDegradation("resolveHubWindSpeedMs", hubId, weatherData);
            return weatherData != null && weatherData.isAvailable()
                    ? weatherData.data().windSpeedMs()
                    : null;
        } catch (Exception ex) {
            log.debug("Could not fetch wind speed for hub {}: {}", hubId, ex.getMessage());
            return null;
        }
    }

    private AirspaceEval evaluateCorridorAirspace(
            List<List<Double>> corridor,
            double corridorDistanceM,
            double defaultAlt,
            ZonedDateTime now,
            double speedMps) {
        if (airspaceClientService == null || corridor == null || corridor.size() < 2) {
            return new AirspaceEval(true, false, null);
        }
        ZonedDateTime eta = now.plusSeconds(Math.max(60L, (long) Math.ceil(corridorDistanceM / Math.max(1.0, speedMps))));
        AirspacePathCheckResultVm result = airspaceClientService.checkPath(corridor, defaultAlt, now, eta);
        if (result == null) {
            return new AirspaceEval(true, false, null);
        }
        String blocking = FlightContingencyPlanner.extractBlockingZoneSummary(result);
        return blocking == null
                ? new AirspaceEval(true, true, null)
                : new AirspaceEval(false, true, blocking);
    }

    private DeconflictionResult deconflictCorridorVertically(
            Flight flight,
            List<List<Double>> baseCorridor,
            double corridorDistanceM,
            double baseCruiseAlt,
            DroneBriefVm drone,
            ZonedDateTime now,
            double speedMps) {
        if (trajectory4DChecker == null || baseCorridor == null || baseCorridor.size() < 2) {
            return new DeconflictionResult(baseCorridor, true, 0.0);
        }
        ZonedDateTime eta = now.plusSeconds(Math.max(60L, (long) Math.ceil(corridorDistanceM / Math.max(1.0, speedMps))));
        Optional<TrajectoryDeconflictionResult> baseCheck = trajectory4DChecker.checkCorridor4D(
                flight, baseCorridor, now, eta, speedMps);
        if (baseCheck.isEmpty() || baseCheck.get().clear()) {
            return new DeconflictionResult(baseCorridor, true, 0.0);
        }

        double maxAllowedAlt = drone != null && drone.maxAltitude() != null && drone.maxAltitude() > 40.0
                ? drone.maxAltitude()
                : 400.0;
        double[] candidateOffsets = {20.0, -20.0};
        for (double offset : candidateOffsets) {
            double targetAlt = baseCruiseAlt + offset;
            if (targetAlt < 40.0 || targetAlt > maxAllowedAlt) {
                continue;
            }
            List<List<Double>> shifted = FlightContingencyPlanner.shiftCorridorCruiseAltitude(
                    baseCorridor, offset, 40.0, maxAllowedAlt);
            AirspaceEval shiftedAirspace = evaluateCorridorAirspace(
                    shifted, corridorDistanceM + Math.abs(offset), targetAlt, now, speedMps);
            if (!shiftedAirspace.clear()) {
                continue;
            }
            Optional<TrajectoryDeconflictionResult> shiftedCheck = trajectory4DChecker.checkCorridor4D(
                    flight, shifted, now, eta, speedMps);
            if (shiftedCheck.isEmpty() || shiftedCheck.get().clear()) {
                return new DeconflictionResult(shifted, true, offset);
            }
        }
        return new DeconflictionResult(baseCorridor, false, 0.0);
    }

    private Optional<AlternateHubCandidate> findSafeAlternateHub(
            Flight flight,
            String excludeHubId,
            double curLat,
            double curLon,
            double safeAlt,
            DroneBriefVm drone,
            TelemetryBriefVm telemetry,
            ZonedDateTime now,
            double speedMps) {
        if (hubClientService == null) {
            return Optional.empty();
        }
        List<HubBriefVm> activeHubs = hubClientService.getActiveHubs();
        if (activeHubs == null || activeHubs.isEmpty()) {
            return Optional.empty();
        }
        double optimisticMaxReachM = FlightContingencyPlanner.estimateOptimisticMaxReachMeters(flight, drone, telemetry);
        if (optimisticMaxReachM <= 0.0) {
            return Optional.empty();
        }

        record ScoredHub(HubBriefVm hub, double straightDistM) {
        }

        List<ScoredHub> candidates = new ArrayList<>();
        for (HubBriefVm h : activeHubs) {
            if (h == null || !hasValidCoordinates(h) || h.id() == null || h.id().equals(excludeHubId)) {
                continue;
            }
            if (h.status() != null && !"active".equalsIgnoreCase(h.status())) {
                continue;
            }
            double straightDistM = haversineMeters(curLat, curLon, h.location().lat(), h.location().lng());
            if (straightDistM > optimisticMaxReachM) {
                continue;
            }
            candidates.add(new ScoredHub(h, straightDistM));
        }

        candidates.sort(Comparator
                .comparingInt((ScoredHub s) -> Boolean.TRUE.equals(s.hub().emiHazardPresent()) ? 1 : 0)
                .thenComparingInt(s -> Boolean.FALSE.equals(s.hub().geometryCompliant()) ? 1 : 0)
                .thenComparingDouble(ScoredHub::straightDistM));

        for (ScoredHub scored : candidates) {
            HubBriefVm hub = scored.hub();
            if (hub.maxSimultaneousDrones() != null
                    && flightRepository.countByArrivalHubIdAndStatusIn(hub.id(), CAPACITY_CONFLICT_STATUSES)
                            >= hub.maxSimultaneousDrones()) {
                continue;
            }
            List<List<Double>> corridor = FlightContingencyPlanner.buildTwoPhaseContingencyCorridor(
                    curLat, curLon, safeAlt, hub.location().lat(), hub.location().lng());
            double distM = FlightContingencyPlanner.calculateCorridorDistanceMeters(corridor);
            AirspaceEval airspaceEval = evaluateCorridorAirspace(corridor, distM, safeAlt, now, speedMps);
            if (!airspaceEval.clear()) {
                continue;
            }
            Double windMs = resolveHubWindSpeedMs(hub.id());
            FlightContingencyPlanner.EnergyCheck energy = FlightContingencyPlanner.evaluateContingencyEnergy(
                    energyModelService, flight, drone, telemetry, distM, windMs);
            if (!energy.feasible()) {
                continue;
            }
            return Optional.of(new AlternateHubCandidate(hub, corridor, distM, energy, airspaceEval.verified()));
        }
        return Optional.empty();
    }

    private Flight persistContingencyCorridor(
            String id,
            Flight fallbackFlight,
            String newArrivalHubId,
            List<List<Double>> corridor,
            String noteLine,
            String eventHubId,
            String eventReason) {
        Flight savedFlight = runFlightMutation(id, fallbackFlight, target -> {
            if (target.getStatus() != FlightStatus.ACTIVE && target.getStatus() != FlightStatus.DIVERTED) {
                throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                        "Only active or diverted flights can enter contingency mode");
            }
            if (newArrivalHubId != null && !newArrivalHubId.isBlank()) {
                target.setArrivalHubId(newArrivalHubId);
            }
            if (corridor != null && corridor.size() >= 2) {
                target.setContingencyRoute(GeoJsonLineString.of(corridor));
            }
            target.setStatus(FlightStatus.DIVERTED);
            target.setConformanceStatus(ConformanceStatus.CONFORMANT);
            target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
            if (noteLine != null && !noteLine.isBlank()) {
                String updatedNotes = (target.getNotes() != null ? target.getNotes() + "\n" : "") + noteLine.trim();
                target.setNotes(updatedNotes);
            }
            Flight persisted = flightRepository.saveAndFlush(target);
            publishEvent(FlightLifecycleEvent.FLIGHT_DIVERTED, persisted, eventHubId, null, eventReason);
            publishConformanceResolved(persisted, "Flight executing validated contingency corridor");
            return persisted;
        });
        if (conformanceService != null) {
            conformanceService.clearCommandedAltitudeOverride(id);
            if (corridor != null && corridor.size() >= 2) {
                conformanceService.recordContingencyCorridor(id, corridor);
            }
        }
        return savedFlight;
    }

    private boolean dispatchContingencyCommand(Flight flight, String commandType, String payloadJson) {
        if (droneClientService == null || flight == null
                || flight.getDroneId() == null || flight.getDroneId().isBlank()) {
            return false;
        }
        return droneClientService.dispatchDroneCommand(
                flight.getDroneId().trim(), commandType, flight.getId(), payloadJson);
    }

    private List<List<Double>> buildBacktrackRthCorridor(
            List<List<Double>> plannedCoords,
            double curLat,
            double curLon,
            double curAlt,
            double safeRtlAlt,
            double depLat,
            double depLon) {
        return FlightContingencyPlanner.buildBacktrackRthCorridor(
                plannedCoords, curLat, curLon, curAlt, safeRtlAlt, depLat, depLon).coordinates();
    }

    private List<List<Double>> buildTwoPhaseContingencyCorridor(
            double curLat,
            double curLon,
            double safeAlt,
            double destLat,
            double destLon) {
        return FlightContingencyPlanner.buildTwoPhaseContingencyCorridor(
                curLat, curLon, safeAlt, destLat, destLon);
    }

    private void validateExternalDroneAtDepartureHub(Flight flight, Optional<TelemetryBriefVm> preloadedTelemetry) {
        if (telemetryClientService == null || flight.getDroneId() == null || flight.getDroneId().isBlank()) {
            return;
        }
        Optional<TelemetryBriefVm> latestOpt = preloadedTelemetry != null
                ? preloadedTelemetry
                : telemetryClientService.getLatestDroneTelemetry(flight.getDroneId().trim());
        if (latestOpt.isEmpty()) {
            return;
        }
        TelemetryBriefVm tel = latestOpt.get();
        if (!tel.isExternalSource() || tel.latitude() == null || tel.longitude() == null || tel.timestamp() == null) {
            return;
        }
        long ageSec = Duration.between(tel.timestamp(), ZonedDateTime.now()).abs().toSeconds();
        if (ageSec > EXTERNAL_TELEMETRY_FRESHNESS_SEC) {
            return;
        }

        Double depLat = null;
        Double depLon = null;
        if (flight.getDepartureHubId() != null && !flight.getDepartureHubId().isBlank() && hubClientService != null) {
            try {
                Optional<HubBriefVm> hubOpt = hubClientService.getHubById(flight.getDepartureHubId().trim());
                if (hubOpt.isPresent() && hasValidCoordinates(hubOpt.get())) {
                    depLat = hubOpt.get().location().lat();
                    depLon = hubOpt.get().location().lng();
                }
            } catch (Exception ex) {
                log.debug("Could not resolve departure hub {} for live GPS gate: {}", flight.getDepartureHubId(),
                        ex.getMessage());
            }
        }
        if (depLat == null || depLon == null) {
            List<List<Double>> coords = parseRouteCoordinates(flight.getPlannedRoute());
            if (!coords.isEmpty() && coords.getFirst() != null && coords.getFirst().size() >= 2) {
                depLon = coords.getFirst().get(0);
                depLat = coords.getFirst().get(1);
            }
        }
        if (depLat == null || depLon == null) {
            return;
        }

        double distanceM = haversineMeters(tel.latitude(), tel.longitude(), depLat, depLon);
        if (distanceM > departureGpsMaxDistanceM) {
            log.warn(
                    "Blocked startFlight for {} (drone={}): live external GPS [{}, {}] is {}m from departure hub {} (limit {}m)",
                    flight.getFlightNumber(), flight.getDroneId(), tel.latitude(), tel.longitude(),
                    Math.round(distanceM), flight.getDepartureHubId(), Math.round(departureGpsMaxDistanceM));
            throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                    java.util.Map.of(
                            "departureHubId",
                            flight.getDepartureHubId() != null ? flight.getDepartureHubId() : "unknown",
                            "actualDistanceMeters", String.valueOf(Math.round(distanceM)),
                            "maxAllowedMeters", String.valueOf(Math.round(departureGpsMaxDistanceM))));
        }
    }

    private void validateLiveBatteryForTakeoff(
            Flight flight,
            DroneBriefVm drone,
            WeatherGoNoGoSnapshot liveWeather) {
        double distanceM = calculateRouteHorizontalDistance(flight.getPlannedRoute());
        if (distanceM <= 0.0) {
            return;
        }
        double hoverSec = 0.0;
        if (flight.getWaypoints() != null) {
            for (var wp : flight.getWaypoints()) {
                if (wp != null && wp.hoverDurationSec() != null && wp.hoverDurationSec() > 0) {
                    hoverSec += wp.hoverDurationSec();
                }
            }
        }
        double payloadKg = flight.getPayloadWeightKg() != null ? flight.getPayloadWeightKg() : 0.0;
        Double windSpeedMs = liveWeather != null && liveWeather.windSpeedMs() != null
                ? Math.max(0.0, liveWeather.windSpeedMs())
                : null;
        Double windDirectionDeg = liveWeather != null && liveWeather.windDirectionDeg() != null
                ? liveWeather.windDirectionDeg().doubleValue()
                : null;
        Double windGustMs = liveWeather != null && liveWeather.windGustMs() != null && liveWeather.windGustMs() > 0.0
                ? liveWeather.windGustMs()
                : null;

        if (energyModelService != null) {
            DroneEnergySpecVm spec = new DroneEnergySpecVm(
                    drone.batteryCapacityWh(),
                    drone.hoverPowerW(),
                    drone.cruisePowerW(),
                    drone.cruiseSpeedMs(),
                    drone.batteryHealthPct(),
                    drone.windToleranceMs(),
                    drone.maxPayload(),
                    drone.maxFlightTimeMin(),
                    drone.currentBatteryPct());
            List<List<Double>> routeCoords = flight.getPlannedRoute() != null
                    ? flight.getPlannedRoute().coordinates()
                    : null;
            EnergyCalculationResultVm calc = energyModelService.calculateEnergy(
                    spec,
                    new MissionProfileVm(distanceM, hoverSec, payloadKg, routeCoords),
                    new EnvConditionsVm(windSpeedMs, windDirectionDeg, windGustMs));
            if (calc.usableWh() < calc.requiredWh()) {
                throw new BadRequestException(MessageCode.INSUFFICIENT_BATTERY_FOR_FLIGHT,
                        "currentBatteryPct", String.format("%.1f%%", drone.currentBatteryPct()),
                        "usableWh", String.format("%.1f", calc.usableWh()),
                        "requiredWh", String.format("%.1f", calc.requiredWh()));
            }
        } else {
            double healthPct = drone.batteryHealthPct() != null ? drone.batteryHealthPct() : 100.0;
            double usableWh = drone.batteryCapacityWh() * (drone.currentBatteryPct() / 100.0)
                    * (healthPct / 100.0) * (1.0 - FeasibilityConfig.RESERVE_FRACTION);
            double cruisePowerW = drone.cruisePowerW() != null && drone.cruisePowerW() > 0
                    ? drone.cruisePowerW()
                    : FeasibilityConfig.DEFAULT_CRUISE_POWER_W;
            double hoverPowerW = drone.hoverPowerW() != null && drone.hoverPowerW() > 0
                    ? drone.hoverPowerW()
                    : FeasibilityConfig.DEFAULT_HOVER_POWER_W;
            double cruiseSpeedMs = drone.cruiseSpeedMs() != null && drone.cruiseSpeedMs() > 0
                    ? drone.cruiseSpeedMs()
                    : FeasibilityConfig.DEFAULT_CRUISE_SPEED_MS;
            double windToleranceMs = drone.windToleranceMs() != null && drone.windToleranceMs() > 0
                    ? drone.windToleranceMs()
                    : FeasibilityConfig.DEFAULT_WIND_TOLERANCE_MS;
            double maxPayload = drone.maxPayload() != null && drone.maxPayload() > 0
                    ? drone.maxPayload()
                    : FeasibilityConfig.DEFAULT_MAX_PAYLOAD_KG;
            double payloadFactor = 1.0 + FeasibilityConfig.K_PAYLOAD * (payloadKg / maxPayload);
            double windFactor = (windSpeedMs != null && windSpeedMs > 0.0)
                    ? (1.0 + FeasibilityConfig.K_WIND * (windSpeedMs / windToleranceMs))
                    : 1.0;
            double cruiseWh = cruisePowerW * ((distanceM / cruiseSpeedMs) / 3600.0) * payloadFactor * windFactor;
            double hoverWh = hoverPowerW * (hoverSec / 3600.0) * payloadFactor;
            double requiredWh = (cruiseWh + hoverWh) * (1.0 + FeasibilityConfig.CLIMB_SURCHARGE);
            if (usableWh < requiredWh) {
                throw new BadRequestException(MessageCode.INSUFFICIENT_BATTERY_FOR_FLIGHT,
                        "currentBatteryPct", String.format("%.1f%%", drone.currentBatteryPct()),
                        "usableWh", String.format("%.1f", usableWh),
                        "requiredWh", String.format("%.1f", requiredWh));
            }
        }
    }

    private double calculateRouteHorizontalDistance(GeoJsonLineString route) {
        if (route == null || route.coordinates() == null || route.coordinates().size() < 2) {
            return 0.0;
        }
        double total = 0.0;
        List<List<Double>> coords = route.coordinates();
        for (int i = 0; i < coords.size() - 1; i++) {
            List<Double> p1 = coords.get(i);
            List<Double> p2 = coords.get(i + 1);
            if (p1 != null && p2 != null && p1.size() >= 2 && p2.size() >= 2) {
                total += haversineMeters(p1.get(1), p1.get(0), p2.get(1), p2.get(0));
            }
        }
        return total;
    }

    private void validateScheduleWindow(ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival) {
        if (scheduledDeparture != null && scheduledArrival != null && !scheduledArrival.isAfter(scheduledDeparture)) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_SCHEDULE);
        }
    }

    @Override
    public SoraAssessmentVm assessFlightSora(String id) {
        if (soraAssessmentService == null) {
            throw new UnsupportedOperationException("SoraAssessmentService is not configured");
        }
        return soraAssessmentService.assessAndPersistFlight(id);
    }

    private void validateStrategicPlanHorizon(ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival) {
        ZonedDateTime maxAllowed = ZonedDateTime.now().plusDays(OI_MAX_PLAN_HORIZON_DAYS);
        if ((scheduledDeparture != null && scheduledDeparture.isAfter(maxAllowed))
                || (scheduledArrival != null && scheduledArrival.isAfter(maxAllowed))) {
            throw new BadRequestException(MessageCode.FLIGHT_PLAN_HORIZON_EXCEEDED,
                    "maxDays", String.valueOf(OI_MAX_PLAN_HORIZON_DAYS));
        }
    }

    private void validateStrategicVertexLimit(int waypointCount, int routeCount) {
        int maxCount = Math.max(waypointCount, routeCount);
        if (maxCount > OI_MAX_VERTICES) {
            throw new BadRequestException(MessageCode.FLIGHT_ROUTE_VERTICES_EXCEEDED,
                    "maxVertices", String.valueOf(OI_MAX_VERTICES),
                    "count", String.valueOf(maxCount));
        }
    }

    private void normalizeOperationProfile(Flight target, DroneBriefVm drone) {
        if (target.getOperationCategory() == null) {
            target.setOperationCategory(OperationCategory.SPECIFIC);
        }
        if (target.getVlosMode() == null) {
            target.setVlosMode(VisualLineOfSightMode.BVLOS);
        }
        if (target.getLostC2LinkProcedure() == null) {
            target.setLostC2LinkProcedure(LostC2LinkProcedure.RETURN_TO_HOME);
        }
        if (target.getIdentificationTechnology() == null) {
            target.setIdentificationTechnology(IdentificationTechnology.NETWORK_REMOTE_ID);
        }
        if (target.getPopulationDensityClass() == null) {
            target.setPopulationDensityClass(PopulationDensityClass.SUBURBAN_UNDER_500);
        }
        if (target.getGroundMitigationScore() == null) {
            target.setGroundMitigationScore(0);
        } else {
            target.setGroundMitigationScore(Math.max(0, Math.min(4, target.getGroundMitigationScore())));
        }
        if (target.getArcStrategicMitigation() == null) {
            target.setArcStrategicMitigation(0);
        } else {
            target.setArcStrategicMitigation(Math.max(0, Math.min(1, target.getArcStrategicMitigation())));
        }
        if (target.getOperationalIntentState() == null) {
            target.setOperationalIntentState(OperationalIntentState.PLANNED);
        }
        boolean emergencyOrSpecial = target.getFlightType() == FlightType.EMERGENCY
                || Boolean.TRUE.equals(target.getSpecialOperation());
        if (emergencyOrSpecial) {
            target.setSpecialOperation(Boolean.TRUE);
            int p = target.getPriority() != null ? target.getPriority() : 100;
            target.setPriority(Math.max(100, p));
        } else {
            target.setSpecialOperation(Boolean.FALSE);
            int p = target.getPriority() != null ? target.getPriority() : 0;
            target.setPriority(Math.max(0, Math.min(100, p)));
        }
        if ((target.getAircraftSerialNumber() == null || target.getAircraftSerialNumber().isBlank())
                && drone != null) {
            String resolvedSn = (drone.cta2063SerialNumber() != null && !drone.cta2063SerialNumber().isBlank())
                    ? drone.cta2063SerialNumber()
                    : drone.serialNumber();
            if (resolvedSn != null && !resolvedSn.isBlank()) {
                target.setAircraftSerialNumber(resolvedSn.trim());
            }
        }
        if (target.getEnduranceMinutes() == null && drone != null && drone.maxFlightTimeMin() != null) {
            target.setEnduranceMinutes((int) Math.round(drone.maxFlightTimeMin()));
        }
    }

    private void validateAnnexIvCompleteness(Flight flight) {
        List<String> missing = new ArrayList<>();
        if (flight.getOperationCategory() == null) {
            missing.add("operationCategory");
        }
        if (flight.getLostC2LinkProcedure() == null) {
            missing.add("lostC2LinkProcedure");
        }
        if (flight.getIdentificationTechnology() == null) {
            missing.add("identificationTechnology");
        }
        if (flight.getCorridorRadiusM() == null || flight.getCorridorRadiusM() < 1.0) {
            missing.add("corridorRadiusM");
        }
        if (flight.getAltitudeBufferM() == null || flight.getAltitudeBufferM() < 1.0) {
            missing.add("altitudeBufferM");
        }
        if (!missing.isEmpty()) {
            throw new BadRequestException(MessageCode.FLIGHT_ANNEX_IV_INCOMPLETE,
                    "missingFields", String.join(", ", missing));
        }
    }

    private void validateDroneScheduleAvailability(
            String droneId,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            Integer minimumTurnaroundMinutes,
            String excludeFlightId) {
        if (droneId == null || scheduledDeparture == null || scheduledArrival == null) {
            return;
        }
        int turnaroundMin = minimumTurnaroundMinutes != null && minimumTurnaroundMinutes > 0
                ? minimumTurnaroundMinutes
                : 0;
        ZonedDateTime effectiveStart = turnaroundMin > 0
                ? scheduledDeparture.minusMinutes(turnaroundMin)
                : scheduledDeparture;
        List<Flight> overlapping = flightRepository.findOverlappingFlights(
                droneId, SCHEDULE_CONFLICT_STATUSES, effectiveStart, scheduledArrival, excludeFlightId);
        if (overlapping != null && !overlapping.isEmpty()) {
            throw new BadRequestException(MessageCode.DRONE_SCHEDULE_CONFLICT, "droneId", droneId);
        }
        List<Flight> existingDroneFlights = flightRepository.findByDroneId(droneId);
        if (existingDroneFlights != null && !existingDroneFlights.isEmpty()) {
            for (Flight existing : existingDroneFlights) {
                if (existing == null || existing.getStatus() == null
                        || !SCHEDULE_CONFLICT_STATUSES.contains(existing.getStatus())
                        || (excludeFlightId != null && excludeFlightId.equals(existing.getId()))
                        || existing.getScheduledDeparture() == null
                        || existing.getScheduledArrival() == null) {
                    continue;
                }
                int existingTurnaround = existing.getMinimumTurnaroundMinutes() != null
                        && existing.getMinimumTurnaroundMinutes() > 0
                                ? existing.getMinimumTurnaroundMinutes()
                                : 0;
                ZonedDateTime existingStart = existingTurnaround > 0
                        ? existing.getScheduledDeparture().minusMinutes(existingTurnaround)
                        : existing.getScheduledDeparture();
                if (existingStart.isBefore(scheduledArrival)
                        && existing.getScheduledArrival().isAfter(effectiveStart)) {
                    throw new BadRequestException(MessageCode.DRONE_SCHEDULE_CONFLICT, "droneId", droneId);
                }
            }
        }
    }

    private void validateHubCapacity(Flight flight, String hubId, HubBriefVm hub, boolean departure) {
        if (hub == null || hubId == null || hubId.isBlank()) {
            return;
        }
        Integer maxCap = hub.maxSimultaneousDrones();
        if (maxCap == null || maxCap <= 0) {
            return;
        }

        ZonedDateTime candidateStart;
        ZonedDateTime candidateEnd;
        if (departure) {
            if (flight.getScheduledDeparture() == null) {
                long count = flightRepository.countByDepartureHubIdAndStatusIn(hubId, CAPACITY_CONFLICT_STATUSES);
                if (count >= maxCap) {
                    throw new BadRequestException(MessageCode.HUB_CAPACITY_EXCEEDED, "hubId", hubId);
                }
                return;
            }
            candidateStart = flight.getScheduledDeparture().minusMinutes(HUB_DEPARTURE_PREP_MINUTES);
            candidateEnd = flight.getScheduledDeparture().plusMinutes(HUB_DEPARTURE_CLIMB_MINUTES);
        } else {
            if (flight.getScheduledArrival() == null) {
                long count = flightRepository.countByArrivalHubIdAndStatusIn(hubId, CAPACITY_CONFLICT_STATUSES);
                if (count >= maxCap) {
                    throw new BadRequestException(MessageCode.HUB_CAPACITY_EXCEEDED, "hubId", hubId);
                }
                return;
            }
            long arrTurnaroundMin = flight.getMinimumTurnaroundMinutes() != null
                    && flight.getMinimumTurnaroundMinutes() > 0
                            ? flight.getMinimumTurnaroundMinutes()
                            : HUB_DEFAULT_ARRIVAL_TURNAROUND_MINUTES;
            candidateStart = flight.getScheduledArrival().minusMinutes(HUB_ARRIVAL_APPROACH_MINUTES);
            candidateEnd = flight.getScheduledArrival().plusMinutes(arrTurnaroundMin);
        }

        List<Flight> nearbyFlights = flightRepository.findHubFlightsInWindow(
                hubId,
                CAPACITY_CONFLICT_STATUSES,
                candidateStart.minusMinutes(HUB_CAPACITY_QUERY_PADDING_MINUTES),
                candidateEnd.plusMinutes(HUB_CAPACITY_QUERY_PADDING_MINUTES),
                flight.getId());
        if (nearbyFlights == null || nearbyFlights.isEmpty()) {
            return;
        }

        record PadEvent(java.time.Instant time, int delta) {
        }

        List<PadEvent> events = new ArrayList<>(nearbyFlights.size() * 2);
        java.time.Instant candStartInst = candidateStart.toInstant();
        java.time.Instant candEndInst = candidateEnd.toInstant();
        for (Flight other : nearbyFlights) {
            if (other == null) {
                continue;
            }
            if (hubId.equals(other.getDepartureHubId()) && other.getScheduledDeparture() != null) {
                java.time.Instant s = other.getScheduledDeparture().minusMinutes(HUB_DEPARTURE_PREP_MINUTES).toInstant();
                java.time.Instant e = other.getScheduledDeparture().plusMinutes(HUB_DEPARTURE_CLIMB_MINUTES).toInstant();
                java.time.Instant os = s.isAfter(candStartInst) ? s : candStartInst;
                java.time.Instant oe = e.isBefore(candEndInst) ? e : candEndInst;
                if (os.isBefore(oe)) {
                    events.add(new PadEvent(os, 1));
                    events.add(new PadEvent(oe, -1));
                }
            }
            if (hubId.equals(other.getArrivalHubId()) && other.getScheduledArrival() != null) {
                long otherTurn = other.getMinimumTurnaroundMinutes() != null && other.getMinimumTurnaroundMinutes() > 0
                        ? other.getMinimumTurnaroundMinutes()
                        : HUB_DEFAULT_ARRIVAL_TURNAROUND_MINUTES;
                java.time.Instant s = other.getScheduledArrival().minusMinutes(HUB_ARRIVAL_APPROACH_MINUTES).toInstant();
                java.time.Instant e = other.getScheduledArrival().plusMinutes(otherTurn).toInstant();
                java.time.Instant os = s.isAfter(candStartInst) ? s : candStartInst;
                java.time.Instant oe = e.isBefore(candEndInst) ? e : candEndInst;
                if (os.isBefore(oe)) {
                    events.add(new PadEvent(os, 1));
                    events.add(new PadEvent(oe, -1));
                }
            }
        }

        if (events.isEmpty()) {
            return;
        }
        events.sort(Comparator.comparing(PadEvent::time).thenComparingInt(PadEvent::delta));
        int active = 0;
        int peak = 0;
        for (PadEvent ev : events) {
            active += ev.delta();
            if (active > peak) {
                peak = active;
            }
        }
        if (peak >= maxCap) {
            throw new BadRequestException(MessageCode.HUB_CAPACITY_EXCEEDED, "hubId", hubId);
        }
    }

    private void runAutomaticPreFlightFeasibility(Flight savedFlight, List<FlightWaypointVm> waypoints, DroneBriefVm preloadedDrone) {
        if (feasibilityService == null || savedFlight.getId() == null) {
            return;
        }
        try {
            double totalHoverS = extractTotalHoverSeconds(waypoints);
            double payloadKg = savedFlight.getPayloadWeightKg() != null ? savedFlight.getPayloadWeightKg() : 0.0;
            FeasibilityResultVm result = feasibilityService.checkFeasibility(
                    savedFlight.getId(),
                    new FeasibilityCheckPostVm(payloadKg, null, null, totalHoverS > 0 ? totalHoverS : null),
                    preloadedDrone,
                    true);
            if (result != null && result.verdict() != null) {
                savedFlight.setFeasibilityVerdict(result.verdict());
            }
        } catch (Exception ex) {
            log.warn("Auto pre-flight feasibility evaluation skipped for flight {}: {}",
                    savedFlight.getId(), ex.getMessage());
        }
    }

    private boolean hasWaypointFeasibilityChange(List<FlightWaypoint> prev, List<FlightWaypointVm> next) {
        if (next == null) {
            return false;
        }
        int prevSize = prev != null ? prev.size() : 0;
        if (prevSize != next.size()) {
            return true;
        }
        for (int i = 0; i < next.size(); i++) {
            FlightWaypoint oldWp = prev.get(i);
            FlightWaypointVm newWp = next.get(i);
            if (oldWp == null && newWp == null) {
                continue;
            }
            if (oldWp == null || newWp == null) {
                return true;
            }
            double oldDelta = oldWp.payloadDeltaKg() != null ? oldWp.payloadDeltaKg() : 0.0;
            double newDelta = newWp.payloadDeltaKg() != null ? newWp.payloadDeltaKg() : 0.0;
            if (!Objects.equals(oldWp.latitude(), newWp.latitude())
                    || !Objects.equals(oldWp.longitude(), newWp.longitude())
                    || !Objects.equals(oldWp.altitude(), newWp.altitude())
                    || !Objects.equals(
                            resolveHoverDurationSec(oldWp.hoverDurationSec(), oldWp.actions()),
                            resolveHoverDurationSec(newWp.hoverDurationSec(), newWp.actions()))
                    || Double.compare(oldDelta, newDelta) != 0) {
                return true;
            }
        }
        return false;
    }

    private double resolveHoverDurationSec(Integer hoverDurationSec, java.util.Map<String, Object> actions) {
        if (hoverDurationSec != null && hoverDurationSec > 0) {
            return hoverDurationSec.doubleValue();
        }
        if (actions != null) {
            Object raw = actions.get("durationS");
            if (raw == null) {
                raw = actions.get("hoverDurationSec");
            }
            if (raw instanceof Number n && n.doubleValue() > 0) {
                return n.doubleValue();
            }
        }
        return 0.0;
    }

    private double extractTotalHoverSeconds(List<FlightWaypointVm> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        for (FlightWaypointVm wp : waypoints) {
            if (wp != null) {
                total += resolveHoverDurationSec(wp.hoverDurationSec(), wp.actions());
            }
        }
        return total;
    }

    private record TelemetryCompletionSnapshot(GeoJsonLineString actualRoute, Double endingBatteryPct) {
    }

    private Flight runFlightMutation(String id, Flight fallbackFlight, Function<Flight, Flight> mutator) {
        if (transactionTemplate == null) {
            return mutator.apply(fallbackFlight);
        }
        return transactionTemplate.execute(status -> {
            Flight locked = flightRepository.findByIdForUpdate(id)
                    .or(() -> flightRepository.findById(id))
                    .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
            return mutator.apply(locked);
        });
    }

    private TelemetryCompletionSnapshot fetchTelemetryCompletionSnapshot(Flight flight) {
        if (telemetryClientService == null) {
            return new TelemetryCompletionSnapshot(null, null);
        }
        GeoJsonLineString computedRoute = null;
        Double endingBattery = null;
        try {
            List<TelemetryBriefVm> track = telemetryClientService.getFlightTrack(flight.getId());
            if (track != null && !track.isEmpty()) {
                for (int i = track.size() - 1; i >= 0; i--) {
                    if (track.get(i).batteryPercentage() != null) {
                        endingBattery = track.get(i).batteryPercentage();
                        break;
                    }
                }
                if (isRouteEmpty(flight.getActualRoute()) && track.size() >= 2) {
                    List<List<Double>> coords = track.stream()
                            .filter(t -> t.longitude() != null && t.latitude() != null)
                            .map(t -> List.of(t.longitude(), t.latitude(),
                                    Objects.requireNonNullElse(t.getEffectiveAltitudeAgl(), 0.0)))
                            .toList();
                    if (coords.size() >= 2) {
                        computedRoute = GeoJsonLineString.of(coords);
                    }
                }
            }
            if (endingBattery == null && flight.getEndingBatteryPct() == null) {
                endingBattery = telemetryClientService.getLatestFlightTelemetry(flight.getId())
                        .map(TelemetryBriefVm::batteryPercentage)
                        .orElse(null);
            }
        } catch (Exception ex) {
            log.warn("Failed to populate actualRoute / endingBattery from telemetry for flight {}: {}",
                    flight.getId(), ex.getMessage());
        }
        return new TelemetryCompletionSnapshot(computedRoute, endingBattery);
    }

    private void applyTelemetrySnapshot(Flight target, TelemetryCompletionSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        if (snapshot.endingBatteryPct() != null) {
            target.setEndingBatteryPct(snapshot.endingBatteryPct());
        }
        if (snapshot.actualRoute() != null && isRouteEmpty(target.getActualRoute())) {
            target.setActualRoute(snapshot.actualRoute());
        }
    }

    private boolean isRouteEmpty(GeoJsonLineString route) {
        if (route == null || route.coordinates() == null) {
            return true;
        }
        return route.coordinates().size() < 2;
    }

    private List<List<Double>> parseRouteCoordinates(GeoJsonLineString route) {
        return route != null && route.coordinates() != null ? route.coordinates() : List.of();
    }

    private GeoJsonLineString buildPlannedRoute(FlightPostVm postVm, HubBriefVm depHub, HubBriefVm arrHub) {
        if (postVm.plannedRoute() != null && postVm.plannedRoute().coordinates() != null
                && !postVm.plannedRoute().coordinates().isEmpty()) {
            GeoJsonLineString anchoredRoute = ensureVerticalHubShafts(
                    postVm.plannedRoute(), depHub, arrHub, postVm.cruisingAltitudeM());
            if (!isRouteEmpty(anchoredRoute)) {
                return anchoredRoute;
            }
        }

        if (postVm.waypoints() != null && !postVm.waypoints().isEmpty()) {
            List<List<Double>> anchored = anchorWaypointsWithHubs(
                    postVm.waypoints(), depHub, arrHub, postVm.cruisingAltitudeM());
            if (anchored.size() >= 2) {
                return GeoJsonLineString.of(anchored);
            }
        }

        List<List<Double>> fallbackCoords = anchorWaypointsWithHubs(
                List.of(), depHub, arrHub, postVm.cruisingAltitudeM());
        return GeoJsonLineString.of(fallbackCoords);
    }

    private GeoJsonLineString ensureVerticalHubShafts(
            GeoJsonLineStringVm route,
            HubBriefVm depHub,
            HubBriefVm arrHub,
            Double cruisingAltitudeM) {
        List<List<Double>> raw = route != null && route.coordinates() != null ? route.coordinates() : List.of();
        double effectiveCruiseAlt = cruisingAltitudeM != null && cruisingAltitudeM > 0
                ? cruisingAltitudeM
                : DEFAULT_CRUISING_ALT_AGL;

        List<List<Double>> pts = new ArrayList<>();
        for (List<Double> c : raw) {
            if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                double z = c.size() >= 3 && c.get(2) != null ? Math.max(0.0, c.get(2)) : effectiveCruiseAlt;
                pts.add(List.of(c.get(0), c.get(1), z));
            }
        }
        if (pts.isEmpty()) {
            return GeoJsonLineString.empty();
        }

        boolean hasDepHub = hasValidCoordinates(depHub);
        boolean hasArrHub = hasValidCoordinates(arrHub);

        double expectedDepSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, effectiveCruiseAlt);
        boolean alreadyHasDepShaft = pts.size() >= 2
                && haversineMeters(pts.get(0).get(1), pts.get(0).get(0), pts.get(1).get(1), pts.get(1).get(0)) <= 2.0
                && pts.get(0).get(2) <= 1.0
                && pts.get(1).get(2) >= 5.0
                && pts.get(1).get(2) <= expectedDepSafe + 1.0
                && (!hasDepHub || haversineMeters(
                        depHub.location().lat(), depHub.location().lng(), pts.get(0).get(1),
                        pts.get(0).get(0)) <= HUB_ANCHOR_THRESHOLD_M);

        boolean alreadyHasArrShaft = pts.size() >= 2
                && haversineMeters(
                        pts.get(pts.size() - 2).get(1), pts.get(pts.size() - 2).get(0),
                        pts.getLast().get(1), pts.getLast().get(0)) <= 2.0
                && pts.getLast().get(2) <= 1.0
                && pts.get(pts.size() - 2).get(2) >= 5.0
                && pts.get(pts.size() - 2).get(2) <= expectedDepSafe + 1.0
                && (!hasArrHub || haversineMeters(
                        arrHub.location().lat(), arrHub.location().lng(), pts.getLast().get(1),
                        pts.getLast().get(0)) <= HUB_ANCHOR_THRESHOLD_M);

        if (alreadyHasDepShaft && alreadyHasArrShaft) {
            return GeoJsonLineString.of(pts);
        }

        List<FlightWaypointVm> intermediateWaypoints = new ArrayList<>();
        int lastIdx = pts.size() - 1;
        for (int i = 0; i < pts.size(); i++) {
            List<Double> p = pts.get(i);
            if (i <= 1 && hasDepHub && haversineMeters(
                    depHub.location().lat(), depHub.location().lng(), p.get(1), p.get(0)) <= HUB_ANCHOR_THRESHOLD_M) {
                continue;
            }
            if (i >= lastIdx - 1 && hasArrHub && haversineMeters(
                    arrHub.location().lat(), arrHub.location().lng(), p.get(1), p.get(0)) <= HUB_ANCHOR_THRESHOLD_M) {
                continue;
            }
            intermediateWaypoints.add(new FlightWaypointVm(
                    intermediateWaypoints.size() + 1,
                    "WP-" + (intermediateWaypoints.size() + 1),
                    p.get(1),
                    p.get(0),
                    p.get(2),
                    null,
                    null));
        }

        List<List<Double>> rebuilt = anchorWaypointsWithHubs(
                intermediateWaypoints, depHub, arrHub, effectiveCruiseAlt);
        return rebuilt.size() >= 2 ? GeoJsonLineString.of(rebuilt) : GeoJsonLineString.of(pts);
    }

    /**
     * Two-Phase VTOL Takeoff & Landing AGL hub anchoring:
     * 1) Takeoff: vertical pad clearance 0m -> H_safe (20m) at departure hub, then
     * slant climb to TOC at cruise altitude.
     * 2) Landing: slant descent from TOD at cruise altitude to H_safe (20m) over
     * arrival hub, then vertical landing 20m -> 0m.
     * Ensures trajectories clear near-ground obstacles and stay >= 20m AGL across
     * corridor floors.
     */
    private List<List<Double>> anchorWaypointsWithHubs(
            List<FlightWaypointVm> waypoints,
            HubBriefVm depHub,
            HubBriefVm arrHub,
            Double cruisingAltitudeM) {
        double fallbackAlt = cruisingAltitudeM != null && cruisingAltitudeM > 0
                ? cruisingAltitudeM
                : DEFAULT_CRUISING_ALT_AGL;

        boolean hasDep = hasValidCoordinates(depHub);
        boolean hasArr = hasValidCoordinates(arrHub);

        List<List<Double>> filteredPoints = new ArrayList<>();
        Double firstAirAlt = null;
        Double lastAirAlt = null;

        if (waypoints != null) {
            int lastWpIdx = waypoints.size() - 1;
            for (int i = 0; i < waypoints.size(); i++) {
                FlightWaypointVm wp = waypoints.get(i);
                if (wp == null || wp.longitude() == null || wp.latitude() == null) {
                    continue;
                }
                double lon = wp.longitude();
                double lat = wp.latitude();
                double alt = wp.altitude() != null ? Math.max(0.0, wp.altitude()) : fallbackAlt;

                if (i == 0 && hasDep && alt <= TAKEOFF_SAFE_CLEARANCE_M
                        && haversineMeters(depHub.location().lat(), depHub.location().lng(), lat,
                                lon) <= HUB_ANCHOR_THRESHOLD_M) {
                    continue;
                }
                if (i == lastWpIdx && hasArr && alt <= TAKEOFF_SAFE_CLEARANCE_M
                        && haversineMeters(arrHub.location().lat(), arrHub.location().lng(), lat,
                                lon) <= HUB_ANCHOR_THRESHOLD_M) {
                    continue;
                }

                if (alt > 0.0) {
                    if (firstAirAlt == null) {
                        firstAirAlt = alt;
                    }
                    lastAirAlt = alt;
                }
                filteredPoints.add(List.of(lon, lat, alt));
            }
        }

        double depCruiseAlt = firstAirAlt != null ? firstAirAlt : fallbackAlt;
        double arrCruiseAlt = lastAirAlt != null ? lastAirAlt : depCruiseAlt;
        boolean hasIntermediates = !filteredPoints.isEmpty();

        List<List<Double>> coords = new ArrayList<>();

        if (hasDep) {
            double depLat = depHub.location().lat();
            double depLon = depHub.location().lng();
            double hSafeDep = Math.min(TAKEOFF_SAFE_CLEARANCE_M, depCruiseAlt);
            coords.add(List.of(depLon, depLat, 0.0));
            coords.add(List.of(depLon, depLat, hSafeDep));

            Double targetLon = hasIntermediates
                    ? filteredPoints.getFirst().get(0)
                    : (hasArr ? arrHub.location().lng() : null);
            Double targetLat = hasIntermediates
                    ? filteredPoints.getFirst().get(1)
                    : (hasArr ? arrHub.location().lat() : null);

            if (targetLon != null && targetLat != null) {
                double distToTarget = haversineMeters(depLat, depLon, targetLat, targetLon);
                if (distToTarget <= 2.0) {
                    boolean firstProvidesCruise = hasIntermediates
                            && Math.abs(filteredPoints.getFirst().get(2) - depCruiseAlt) <= 0.5;
                    if (depCruiseAlt > hSafeDep + 0.5 && !firstProvidesCruise) {
                        coords.add(List.of(depLon, depLat, depCruiseAlt));
                    }
                } else if (depCruiseAlt > hSafeDep + 0.5 && distToTarget >= MIN_SLANT_LEG_DISTANCE_M) {
                    double maxFrac = hasIntermediates ? MAX_WAYPOINT_SLANT_FRACTION : MAX_DIRECT_HUB_SLANT_FRACTION;
                    double desiredSlantM = (depCruiseAlt - hSafeDep) / SLANT_CLIMB_GRADIENT;
                    double tocDistM = Math.min(desiredSlantM, distToTarget * maxFrac);
                    double frac = tocDistM / distToTarget;
                    double tocLon = roundCoord(depLon + frac * (targetLon - depLon));
                    double tocLat = roundCoord(depLat + frac * (targetLat - depLat));
                    boolean distinctFromDep = haversineMeters(depLat, depLon, tocLat, tocLon) > 2.0;
                    boolean distinctFromTarget = !hasIntermediates
                            || haversineMeters(targetLat, targetLon, tocLat, tocLon) > 2.0;
                    if (distinctFromDep && distinctFromTarget) {
                        coords.add(List.of(tocLon, tocLat, depCruiseAlt));
                    }
                } else if (depCruiseAlt > hSafeDep + 0.5) {
                    if (!hasIntermediates) {
                        double midLon = roundCoord((depLon + targetLon) / 2.0);
                        double midLat = roundCoord((depLat + targetLat) / 2.0);
                        coords.add(List.of(midLon, midLat, depCruiseAlt));
                    } else if ((depCruiseAlt - hSafeDep) / distToTarget > SLANT_CLIMB_GRADIENT) {
                        coords.add(List.of(depLon, depLat, depCruiseAlt));
                    }
                }
            } else if (depCruiseAlt > hSafeDep + 0.5) {
                coords.add(List.of(depLon, depLat, depCruiseAlt));
            }
        }

        for (int i = 0; i < filteredPoints.size(); i++) {
            List<Double> pt = filteredPoints.get(i);
            if (pt.get(2) <= 0.0) {
                double transitionAlt = !coords.isEmpty() && coords.getLast().get(2) > 0.0
                        ? coords.getLast().get(2)
                        : depCruiseAlt;
                double stopSafeAlt = Math.min(TAKEOFF_SAFE_CLEARANCE_M, transitionAlt);
                coords.add(List.of(pt.get(0), pt.get(1), stopSafeAlt));
                coords.add(List.of(pt.get(0), pt.get(1), 0.0));
                if (i < filteredPoints.size() - 1) {
                    double nextAlt = filteredPoints.get(i + 1).get(2) > 0.0
                            ? filteredPoints.get(i + 1).get(2)
                            : arrCruiseAlt;
                    coords.add(List.of(pt.get(0), pt.get(1), Math.min(TAKEOFF_SAFE_CLEARANCE_M, nextAlt)));
                }
            } else {
                coords.add(pt);
            }
        }

        if (hasArr) {
            double arrLat = arrHub.location().lat();
            double arrLon = arrHub.location().lng();
            if (coords.isEmpty()
                    || coords.getLast().get(2) > 0.0
                    || haversineMeters(arrLat, arrLon, coords.getLast().get(1),
                            coords.getLast().get(0)) > HUB_ANCHOR_THRESHOLD_M) {
                double hSafeArr = Math.min(TAKEOFF_SAFE_CLEARANCE_M, arrCruiseAlt);

                Double originLon = hasIntermediates
                        ? filteredPoints.getLast().get(0)
                        : (hasDep ? depHub.location().lng() : null);
                Double originLat = hasIntermediates
                        ? filteredPoints.getLast().get(1)
                        : (hasDep ? depHub.location().lat() : null);

                if (originLon != null && originLat != null) {
                    double distFromOrigin = haversineMeters(originLat, originLon, arrLat, arrLon);
                    if (distFromOrigin <= 2.0) {
                        boolean alreadyAtArrCruise = !coords.isEmpty()
                                && haversineMeters(arrLat, arrLon, coords.getLast().get(1),
                                        coords.getLast().get(0)) <= 1.0
                                && Math.abs(coords.getLast().get(2) - arrCruiseAlt) <= 0.5;
                        if (arrCruiseAlt > hSafeArr + 0.5 && !alreadyAtArrCruise) {
                            coords.add(List.of(arrLon, arrLat, arrCruiseAlt));
                        }
                    } else if (arrCruiseAlt > hSafeArr + 0.5 && distFromOrigin >= MIN_SLANT_LEG_DISTANCE_M) {
                        double maxFrac = hasIntermediates ? MAX_WAYPOINT_SLANT_FRACTION : MAX_DIRECT_HUB_SLANT_FRACTION;
                        double desiredSlantM = (arrCruiseAlt - hSafeArr) / SLANT_CLIMB_GRADIENT;
                        double todDistFromArrM = Math.min(desiredSlantM, distFromOrigin * maxFrac);
                        double fracFromArr = todDistFromArrM / distFromOrigin;
                        double todLon = roundCoord(arrLon + fracFromArr * (originLon - arrLon));
                        double todLat = roundCoord(arrLat + fracFromArr * (originLat - arrLat));
                        boolean distinctFromArr = haversineMeters(arrLat, arrLon, todLat, todLon) > 2.0;
                        boolean distinctFromOrigin = !hasIntermediates
                                || haversineMeters(originLat, originLon, todLat, todLon) > 2.0;
                        if (distinctFromArr && distinctFromOrigin) {
                            coords.add(List.of(todLon, todLat, arrCruiseAlt));
                        }
                    } else if (hasIntermediates && arrCruiseAlt > hSafeArr + 0.5
                            && (arrCruiseAlt - hSafeArr) / distFromOrigin > SLANT_CLIMB_GRADIENT) {
                        coords.add(List.of(arrLon, arrLat, arrCruiseAlt));
                    }
                } else if (arrCruiseAlt > hSafeArr + 0.5) {
                    coords.add(List.of(arrLon, arrLat, arrCruiseAlt));
                }

                coords.add(List.of(arrLon, arrLat, hSafeArr));
                coords.add(List.of(arrLon, arrLat, 0.0));
            }
        }

        return coords;
    }

    private static double roundCoord(double value) {
        return Math.round(value * 1e7) / 1e7;
    }

    private boolean hasValidCoordinates(HubBriefVm hub) {
        return hub != null && hub.location() != null
                && hub.location().lat() != null && hub.location().lng() != null;
    }

    private double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return EARTH_RADIUS_M * c;
    }

    private void publishEvent(
            String eventType,
            Flight flight,
            String actualLandingHubId,
            Integer waypointIndex,
            String reason) {
        if (flightEventPublisher != null) {
            flightEventPublisher.publish(eventType, flight, actualLandingHubId, waypointIndex, reason);
        }
    }

    private void publishConformanceResolved(Flight flight, String reason) {
        if (flightEventPublisher != null) {
            flightEventPublisher.publishConformanceResolved(flight, reason);
        }
    }

    private void logWeatherDegradation(String operation, String hubId, DegradedData<WeatherGoNoGoSnapshot> weatherData) {
        if (weatherData != null && weatherData.isDegraded()) {
            log.warn("Degraded weather feed during {} for hub {}: status={}, sources={}, asOf={}",
                    operation, hubId, weatherData.status(), weatherData.degradedSources(), weatherData.asOf());
        }
    }

    private static Map<String, Object> toWeatherSnapshot(DegradedData<WeatherGoNoGoSnapshot> weatherData) {
        if (weatherData == null || !weatherData.isAvailable()) return null;
        WeatherGoNoGoSnapshot w = weatherData.data();
        Map<String, Object> snap = new java.util.LinkedHashMap<>();
        snap.put("verdict", w.verdict());
        snap.put("windSpeedMs", w.windSpeedMs());
        snap.put("windGustMs", w.windGustMs());
        snap.put("visibilityM", w.visibilityM());
        snap.put("flightCategory", w.flightCategory());
        snap.put("nearestStation", w.nearestStation());
        snap.put("freshness", weatherData.status().name());
        if (w.qnhHpa() != null) snap.put("qnhHpa", w.qnhHpa());
        if (w.lowestCloudCeilingFtAgl() != null) snap.put("lowestCloudCeilingFtAgl", w.lowestCloudCeilingFtAgl());
        if (w.convectiveActivity() != null) snap.put("convectiveActivity", w.convectiveActivity());
        if (w.precipitationType() != null) snap.put("precipitationType", w.precipitationType());
        if (w.windVariable() != null) snap.put("windVariable", w.windVariable());
        return snap;
    }

    private static <T> Supplier<T> withSecurityContext(SecurityContext context, Supplier<T> delegate) {
        return () -> {
            SecurityContext previous = SecurityContextHolder.getContext();
            try {
                if (context != null) SecurityContextHolder.setContext(context);
                else SecurityContextHolder.clearContext();
                return delegate.get();
            } finally {
                if (previous == null || previous.getAuthentication() == null) SecurityContextHolder.clearContext();
                else SecurityContextHolder.setContext(previous);
            }
        };
    }

    private static Runnable withSecurityContextRunnable(SecurityContext context, Runnable delegate) {
        return () -> withSecurityContext(context, () -> { delegate.run(); return null; }).get();
    }

    private static <T> T joinUnchecked(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException re) throw re;
            throw ex;
        }
    }
}
