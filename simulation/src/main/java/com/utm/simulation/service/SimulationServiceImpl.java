package com.utm.simulation.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.commonlibrary.service.SystemTokenService;
import com.utm.simulation.kafka.SimulationCommandAckPublisher;
import com.utm.simulation.service.client.ConnectivityClientService;
import com.utm.simulation.service.client.FlightClientService;
import com.utm.simulation.service.client.MissionClientService;
import com.utm.simulation.service.client.TelemetryClientService;
import com.utm.simulation.viewmodel.client.MissionSimulationVm;
import com.utm.simulation.viewmodel.client.TelemetryLatestVm;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.simulation.mapper.SimulationMapper;
import com.utm.simulation.model.SimulationEvent;
import com.utm.simulation.model.SimulationSession;
import com.utm.simulation.model.enumeration.EmergencyScenarioType;
import com.utm.simulation.model.enumeration.SimulationStatus;
import com.utm.simulation.repository.SimulationEventRepository;
import com.utm.simulation.repository.SimulationSessionRepository;
import com.utm.simulation.viewmodel.client.FlightDetailVm;
import com.utm.simulation.viewmodel.scenario.InjectScenarioResultVm;
import com.utm.simulation.viewmodel.scenario.InjectScenarioVm;
import com.utm.simulation.viewmodel.scenario.ScenarioCatalogVm;
import com.utm.simulation.viewmodel.session.SimulationEventVm;
import com.utm.simulation.viewmodel.session.SimulationSessionCreateVm;
import com.utm.simulation.viewmodel.session.SimulationSessionListVm;
import com.utm.simulation.viewmodel.session.SimulationSessionVm;
import com.utm.simulation.viewmodel.client.TelemetryPushVm;
import com.utm.simulation.viewmodel.client.WaypointVm;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

@Service
@Slf4j
public class SimulationServiceImpl implements SimulationService {

    private static final double EARTH_RADIUS_METERS = 6371000.0;
    private static final double RAD_TO_DEG = 180.0 / Math.PI;
    private static final double MAX_CONTROLLED_CLIMB_MPS = 4.0;
    private static final double MAX_CONTROLLED_DESCENT_MPS = 3.5;
    private static final double MAX_YAW_RATE_DEG_PER_SEC = 45.0;
    private static final double GRAVITY_MPS2 = 9.80665;
    private static final double BATTERY_CAPACITY_WH = 500.0;
    private static final double MOTOR_FAILURE_DRAG_K = 0.22314355;
    private static final double GPS_OU_TAU_SECONDS = 15.0;
    private static final double TAKEOFF_SAFE_CLEARANCE_M = 20.0;
    private static final double SLANT_CLIMB_GRADIENT = 0.30;
    private static final double MIN_SLANT_LEG_DISTANCE_M = 80.0;
    private static final Set<String> NON_SIMULATABLE_FLIGHT_STATUSES = Set.of(
            "planned", "scheduled", "completed", "cancelled", "rejected", "emergency_landing");

    private final SimulationSessionRepository sessionRepository;
    private final SimulationEventRepository eventRepository;
    private final SimulationMapper simulationMapper;
    private final TelemetryClientService telemetryClientService;
    private final FlightClientService flightClientService;
    private final ObjectMapper objectMapper;
    private final MissionClientService missionClientService;
    private final SystemTokenService systemTokenService;
    private final TransactionTemplate transactionTemplate;
    private SimulationCommandAckPublisher commandAckPublisher;
    private ConnectivityClientService connectivityClientService;
    private volatile long externalTakeoverCheckIntervalMs = 10_000L;

    void setCommandAckPublisher(SimulationCommandAckPublisher commandAckPublisher) {
        this.commandAckPublisher = commandAckPublisher;
    }

    void setConnectivityClientService(ConnectivityClientService connectivityClientService) {
        this.connectivityClientService = connectivityClientService;
    }

    void setExternalTakeoverCheckIntervalMs(long externalTakeoverCheckIntervalMs) {
        this.externalTakeoverCheckIntervalMs = Math.max(0L, externalTakeoverCheckIntervalMs);
    }

    @Autowired
    public SimulationServiceImpl(
            SimulationSessionRepository sessionRepository,
            SimulationEventRepository eventRepository,
            SimulationMapper simulationMapper,
            TelemetryClientService telemetryClientService,
            FlightClientService flightClientService,
            ObjectMapper objectMapper,
            @Autowired(required = false) MissionClientService missionClientService,
            @Autowired(required = false) SystemTokenService systemTokenService,
            @Autowired(required = false) SimulationCommandAckPublisher commandAckPublisher,
            @Autowired(required = false) TransactionTemplate transactionTemplate,
            @Autowired(required = false) ConnectivityClientService connectivityClientService) {
        this.sessionRepository = sessionRepository;
        this.eventRepository = eventRepository;
        this.simulationMapper = simulationMapper;
        this.telemetryClientService = telemetryClientService;
        this.flightClientService = flightClientService;
        this.objectMapper = objectMapper;
        this.missionClientService = missionClientService;
        this.systemTokenService = systemTokenService;
        this.commandAckPublisher = commandAckPublisher;
        this.transactionTemplate = transactionTemplate;
        this.connectivityClientService = connectivityClientService;
    }

    private static final long TELEMETRY_BATCH_FLUSH_MS = 100L;
    private static final int TELEMETRY_BATCH_MAX_SIZE = 100;
    private static final int TELEMETRY_QUEUE_MAX_SIZE = 1_000;

    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2,
            Thread.ofPlatform().daemon(true).name("sim-timer-", 0).factory());
    private final ExecutorService tickExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, SimulationSessionRuntime> activeRuntimes = new ConcurrentHashMap<>();
    private final Map<String, SimulationSessionRuntime> activeRuntimesByFlightId = new ConcurrentHashMap<>();
    private final Map<String, SimulationSessionRuntime> activeRuntimesByDroneId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ReentrantLock> flightBootstrapLocks = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<QueuedTelemetry> telemetryBatchQueue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger queuedTelemetryCount = new AtomicInteger();
    private final AtomicBoolean telemetryFlushInFlight = new AtomicBoolean(false);
    private volatile boolean telemetryBatchFlushEnabled = false;

    @PostConstruct
    void startTelemetryBatchFlusher() {
        if (scheduler.isShutdown()) {
            return;
        }
        telemetryBatchFlushEnabled = true;
        scheduler.scheduleAtFixedRate(this::dispatchTelemetryBatchFlush,
                TELEMETRY_BATCH_FLUSH_MS, TELEMETRY_BATCH_FLUSH_MS, TimeUnit.MILLISECONDS);
    }

    private ReentrantLock acquireFlightLock(String flightId) {
        while (true) {
            ReentrantLock lock = flightBootstrapLocks.computeIfAbsent(flightId, k -> new ReentrantLock());
            lock.lock();
            if (flightBootstrapLocks.get(flightId) == lock) {
                return lock;
            }
            lock.unlock();
        }
    }

    private void releaseFlightLock(String flightId, ReentrantLock lock) {
        try {
            if (!lock.hasQueuedThreads()) {
                flightBootstrapLocks.remove(flightId, lock);
            }
        } finally {
            lock.unlock();
        }
    }

    private void dispatchSimulationTick(SimulationSessionRuntime runtime) {
        synchronized (runtime.tickLifecycleMonitor) {
            if (runtime.tickerSuspended || !runtime.tickInFlight.compareAndSet(false, true)) {
                return;
            }
        }
        try {
            tickExecutor.execute(() -> {
                try {
                    if (!runtime.tickerSuspended) {
                        runSimulationTick(runtime, false);
                    }
                } finally {
                    synchronized (runtime.tickLifecycleMonitor) {
                        runtime.tickInFlight.set(false);
                        runtime.tickLifecycleMonitor.notifyAll();
                    }
                }
            });
        } catch (Throwable ex) {
            synchronized (runtime.tickLifecycleMonitor) {
                runtime.tickInFlight.set(false);
                runtime.tickLifecycleMonitor.notifyAll();
            }
            if (!(ex instanceof RejectedExecutionException)) {
                throw ex;
            }
        }
    }

    private void dispatchTelemetryBatchFlush() {
        if (queuedTelemetryCount.get() <= 0 || !telemetryFlushInFlight.compareAndSet(false, true)) {
            return;
        }
        try {
            tickExecutor.execute(() -> {
                try {
                    flushTelemetryBatch();
                } finally {
                    telemetryFlushInFlight.set(false);
                }
            });
        } catch (RejectedExecutionException ex) {
            telemetryFlushInFlight.set(false);
        }
    }

    private void enqueueOrPushTelemetry(TelemetryPushVm payload, String bearerToken, boolean synchronous) {
        if (payload == null) {
            return;
        }
        if (synchronous || !telemetryBatchFlushEnabled) {
            pushSingleTelemetry(payload, bearerToken);
            return;
        }
        while (queuedTelemetryCount.get() >= TELEMETRY_QUEUE_MAX_SIZE) {
            if (telemetryBatchQueue.poll() != null) {
                queuedTelemetryCount.decrementAndGet();
            } else {
                break;
            }
        }
        telemetryBatchQueue.offer(new QueuedTelemetry(payload, bearerToken));
        queuedTelemetryCount.incrementAndGet();
    }

    void flushTelemetryBatch() {
        while (true) {
            Map<String, List<TelemetryPushVm>> groupedByToken = null;
            int drained = 0;
            while (drained < TELEMETRY_BATCH_MAX_SIZE) {
                QueuedTelemetry item = telemetryBatchQueue.poll();
                if (item == null) {
                    break;
                }
                queuedTelemetryCount.decrementAndGet();
                if (groupedByToken == null) {
                    groupedByToken = new LinkedHashMap<>();
                }
                String tokenKey = (item.bearerToken() != null && !item.bearerToken().isBlank())
                        ? item.bearerToken()
                        : "";
                groupedByToken.computeIfAbsent(tokenKey, k -> new ArrayList<>()).add(item.payload());
                drained++;
            }
            if (groupedByToken == null) {
                return;
            }
            for (Map.Entry<String, List<TelemetryPushVm>> entry : groupedByToken.entrySet()) {
                String token = entry.getKey().isEmpty() ? null : entry.getKey();
                List<TelemetryPushVm> batch = entry.getValue();
                if (batch.size() == 1) {
                    pushSingleTelemetry(batch.getFirst(), token);
                } else {
                    telemetryClientService.pushTelemetryBatch(batch, token);
                }
            }
            if (drained < TELEMETRY_BATCH_MAX_SIZE) {
                return;
            }
        }
    }

    private void pushSingleTelemetry(TelemetryPushVm payload, String bearerToken) {
        if (bearerToken != null && !bearerToken.isBlank()) {
            telemetryClientService.pushTelemetry(payload, bearerToken);
        } else {
            telemetryClientService.pushTelemetry(payload);
        }
    }

    private void registerActiveRuntime(SimulationSessionRuntime runtime) {
        activeRuntimes.put(runtime.sessionId, runtime);
        if (runtime.flightId != null && !runtime.flightId.isBlank()) {
            activeRuntimesByFlightId.put(runtime.flightId, runtime);
        }
        if (runtime.droneId != null && !runtime.droneId.isBlank()) {
            activeRuntimesByDroneId.put(runtime.droneId, runtime);
        }
    }

    private SimulationSessionRuntime registerActiveRuntimeIfAbsent(SimulationSessionRuntime runtime) {
        SimulationSessionRuntime prev = activeRuntimes.putIfAbsent(runtime.sessionId, runtime);
        if (prev != null) {
            return prev;
        }
        if (runtime.flightId != null && !runtime.flightId.isBlank()) {
            activeRuntimesByFlightId.put(runtime.flightId, runtime);
        }
        if (runtime.droneId != null && !runtime.droneId.isBlank()) {
            activeRuntimesByDroneId.put(runtime.droneId, runtime);
        }
        return null;
    }

    private SimulationSessionRuntime unregisterActiveRuntime(String sessionId) {
        SimulationSessionRuntime removed = activeRuntimes.remove(sessionId);
        if (removed != null) {
            removeSecondaryIndexes(removed);
        }
        return removed;
    }

    private void unregisterActiveRuntime(String sessionId, SimulationSessionRuntime expected) {
        if (activeRuntimes.remove(sessionId, expected)) {
            removeSecondaryIndexes(expected);
        }
    }

    private void removeSecondaryIndexes(SimulationSessionRuntime runtime) {
        if (runtime.flightId != null && !runtime.flightId.isBlank()) {
            activeRuntimesByFlightId.remove(runtime.flightId, runtime);
        }
        if (runtime.droneId != null && !runtime.droneId.isBlank()) {
            activeRuntimesByDroneId.remove(runtime.droneId, runtime);
        }
    }

    @PostConstruct
    public void recoverOrphanedSessions() {
        try {
            List<SimulationSession> orphaned = sessionRepository.findByStatusIn(
                    List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED));
            if (!orphaned.isEmpty()) {
                for (SimulationSession session : orphaned) {
                    session.setStatus(SimulationStatus.STOPPED);
                }
                sessionRepository.saveAll(orphaned);
                log.warn("Marked {} orphaned simulation sessions as STOPPED on startup", orphaned.size());
            }
        } catch (Exception ex) {
            log.warn("Failed to recover orphaned simulation sessions on startup: {}", ex.getMessage());
        }
    }

    @Override
    public SimulationSessionVm createSession(SimulationSessionCreateVm createVm) {
        String flightId = createVm.flightId();
        if (flightId != null && !flightId.isBlank()) {
            String lockKey = flightId.trim();
            ReentrantLock lock = acquireFlightLock(lockKey);
            try {
                return createSessionInternal(createVm);
            } finally {
                releaseFlightLock(lockKey, lock);
            }
        }
        return createSessionInternal(createVm);
    }

    private SimulationSessionVm createSessionInternal(SimulationSessionCreateVm createVm) {
        String flightId = createVm.flightId();
        String missionId = createVm.missionId();
        boolean hasFlightId = flightId != null && !flightId.isBlank();
        boolean hasMissionId = missionId != null && !missionId.isBlank();
        boolean hasManualWaypoints = createVm.waypoints() != null && createVm.waypoints().size() >= 2;

        if (!hasFlightId && !hasMissionId && !hasManualWaypoints) {
            throw new BadRequestException(MessageCode.FLIGHT_NOT_FOUND, "id", "null");
        }

        String resolvedFlightId = null;
        String resolvedMissionId = hasMissionId ? missionId.trim() : null;
        String droneId = createVm.droneId();
        String departureHubId = null;
        String arrivalHubId = null;
        Double flightCruiseAlt = null;
        String lostC2LinkProcedure = null;
        List<WaypointVm> waypoints;

        if (hasFlightId) {
            FlightDetailVm flight = flightClientService.getFlightDetail(flightId.trim());
            if (flight == null) {
                throw new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId);
            }
            if (flight.status() != null && NON_SIMULATABLE_FLIGHT_STATUSES.contains(flight.status().trim().toLowerCase(Locale.ROOT))) {
                throw new BadRequestException(MessageCode.FLIGHT_NOT_SIMULATABLE, "flightId", flightId, "status", flight.status());
            }
            droneId = flight.droneId();
            departureHubId = flight.departureHubId();
            arrivalHubId = flight.arrivalHubId();
            flightCruiseAlt = flight.cruisingAltitudeM();
            lostC2LinkProcedure = flight.lostC2LinkProcedure();
            if (droneId == null || droneId.isBlank()) {
                throw new BadRequestException(MessageCode.DRONE_NOT_FOUND, "id",
                        flight.flightNumber() != null ? flight.flightNumber() : flightId);
            }
            if (sessionRepository.existsByDroneIdAndStatusIn(droneId,
                    List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED))) {
                throw new DuplicatedException(MessageCode.SIMULATION_ALREADY_ACTIVE, "droneId", droneId);
            }
            if (sessionRepository.existsByFlightIdAndStatusIn(flightId,
                    List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED))
                    || findActiveRuntime(flightId.trim(), droneId) != null) {
                throw new DuplicatedException(MessageCode.SIMULATION_ALREADY_ACTIVE, "flightId", flightId);
            }
            if (isExternalHardwareActive(droneId, flightId.trim())) {
                throw new DuplicatedException(MessageCode.SIMULATION_BLOCKED_EXTERNAL_DEVICE, "droneId", droneId);
            }
            waypoints = resolveWaypoints(flight);
            if (calculateTotalDistance(waypoints) < 10.0) {
                throw new BadRequestException(MessageCode.INVALID_SIMULATION_WAYPOINTS);
            }
            resolvedFlightId = flight.id() != null ? flight.id() : flightId;
            boolean shouldAutoStartFlight = "authorized".equalsIgnoreCase(flight.status());
            if (shouldAutoStartFlight && !flightClientService.startFlight(resolvedFlightId)) {
                FlightDetailVm refreshed = flightClientService.getFlightDetail(resolvedFlightId);
                if (refreshed == null || refreshed.status() == null
                        || !"active".equalsIgnoreCase(refreshed.status().trim())) {
                    throw new BadRequestException(MessageCode.FLIGHT_NOT_SIMULATABLE,
                            "flightId", resolvedFlightId,
                            "reason", "Failed to start authorized flight before launching simulation");
                }
            }
        } else if (hasMissionId) {
            var missionOpt = missionClientService != null
                    ? missionClientService.getMissionById(resolvedMissionId)
                    : Optional.<MissionSimulationVm>empty();
            if (missionOpt.isEmpty()) {
                throw new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", resolvedMissionId);
            }
            if (droneId == null || droneId.isBlank()) {
                droneId = missionOpt.get().droneId();
            }
            if (droneId == null || droneId.isBlank()) {
                throw new BadRequestException(MessageCode.DRONE_NOT_FOUND, "id", resolvedMissionId);
            }
            if (sessionRepository.existsByDroneIdAndStatusIn(droneId,
                    List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED))) {
                throw new DuplicatedException(MessageCode.SIMULATION_ALREADY_ACTIVE, "droneId", droneId);
            }
            if (isExternalHardwareActive(droneId, null)) {
                throw new DuplicatedException(MessageCode.SIMULATION_BLOCKED_EXTERNAL_DEVICE, "droneId", droneId);
            }
            waypoints = hasManualWaypoints ? createVm.waypoints() : missionClientService.toSimulationWaypoints(missionOpt.get());
            if (waypoints.size() < 2) {
                throw new BadRequestException(MessageCode.INVALID_SIMULATION_WAYPOINTS);
            }
        } else {
            if (droneId == null || droneId.isBlank()) {
                throw new BadRequestException(MessageCode.DRONE_NOT_FOUND, "id", "manual");
            }
            if (sessionRepository.existsByDroneIdAndStatusIn(droneId,
                    List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED))) {
                throw new DuplicatedException(MessageCode.SIMULATION_ALREADY_ACTIVE, "droneId", droneId);
            }
            if (isExternalHardwareActive(droneId, null)) {
                throw new DuplicatedException(MessageCode.SIMULATION_BLOCKED_EXTERNAL_DEVICE, "droneId", droneId);
            }
            waypoints = createVm.waypoints();
        }

        double totalDist = calculateTotalDistance(waypoints);
        if (totalDist < 10.0) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_WAYPOINTS);
        }

        WaypointVm rawFirst = waypoints.getFirst();
        boolean startsFromGround = rawFirst.alt() != null && rawFirst.alt() <= 2.0;
        double effectiveCruiseAlt = flightCruiseAlt != null && flightCruiseAlt > 0.0
                ? flightCruiseAlt
                : resolveFirstAirborneAltitude(waypoints, 50.0);
        if (startsFromGround) {
            waypoints = ensureGroundTakeoffWaypoints(waypoints, rawFirst.lat(), rawFirst.lon(), effectiveCruiseAlt);
        }

        WaypointVm first = waypoints.getFirst();
        double initialHeading = resolveInitialHeading(waypoints);

        SimulationSession entity = simulationMapper.toEntity(createVm);
        entity.setDroneId(droneId);
        entity.setFlightId(resolvedFlightId);
        entity.setMissionId(resolvedMissionId);
        entity.setFlightPhase("TAKEOFF");
        entity.setTickRate(createVm.tickRate());
        entity.setWaypoints(waypoints);
        entity.setStatus(SimulationStatus.RUNNING);
        entity.setCurrentLat(first.lat());
        entity.setCurrentLon(first.lon());
        entity.setCurrentAlt(startsFromGround ? 0.0 : first.alt());
        entity.setCurrentHeading(initialHeading);
        entity.setTotalDistance(totalDist);

        SimulationSession saved = runInTransactionResult(() -> sessionRepository.saveAndFlush(entity));

        long tickPeriodMs = Math.max(100L, Math.round(1000.0 / createVm.tickRate()));
        String currentBearerToken = extractCurrentBearerToken();
        SimulationSessionRuntime runtime = new SimulationSessionRuntime(
                saved, waypoints, currentBearerToken, departureHubId, arrivalHubId,
                effectiveCruiseAlt, lostC2LinkProcedure, tickPeriodMs / 1000.0);
        runtime.takeoffClimbActive = startsFromGround;
        registerActiveRuntime(runtime);
        Runnable scheduleTicks = () -> {
            if (activeRuntimes.get(saved.getId()) == runtime) {
                runtime.scheduledFuture = scheduler.scheduleAtFixedRate(
                        () -> dispatchSimulationTick(runtime),
                        0,
                        tickPeriodMs,
                        TimeUnit.MILLISECONDS);
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    scheduleTicks.run();
                }

                @Override
                public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) {
                        unregisterActiveRuntime(saved.getId(), runtime);
                        runtime.cancelFutures(true);
                    }
                }
            });
        } else {
            scheduleTicks.run();
        }

        log.info(
                "Initialized virtual flight simulation session '{}' for drone '{}' from flight '{}' at speed {} m/s (scale {}x)",
                saved.getId(), droneId, flightId, createVm.speed(), createVm.timeScale());

        return simulationMapper.toVm(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public SimulationSessionListVm getSessions(SimulationStatus status, String droneId, String flightId, String search,
            int limit, int offset) {
        Specification<SimulationSession> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (droneId != null && !droneId.trim().isBlank()) {
                predicates.add(cb.equal(root.get("droneId"), droneId.trim()));
            }
            if (flightId != null && !flightId.trim().isBlank()) {
                predicates.add(cb.equal(root.get("flightId"), flightId.trim()));
            }
            if (search != null && !search.trim().isBlank()) {
                String searchPattern = "%" + search.trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("flightId")), searchPattern),
                        cb.like(cb.lower(root.get("droneId")), searchPattern),
                        cb.like(cb.lower(root.get("activeScenario")), searchPattern)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Sort sort = Sort.by(Sort.Direction.DESC, "createdOn");

        if (limit <= 0) {
            List<SimulationSession> all = sessionRepository.findAll(spec, sort);
            List<SimulationSessionVm> items = all.stream()
                    .map(this::syncWithRuntime)
                    .map(simulationMapper::toVm)
                    .toList();
            return SimulationSessionListVm.of(items, items.size());
        }

        int pageSize = limit;
        int pageNumber = offset > 0 ? (offset / pageSize) : 0;
        Pageable pageable = PageRequest.of(pageNumber, pageSize, sort);

        Page<SimulationSession> page = sessionRepository.findAll(spec, pageable);
        List<SimulationSessionVm> items = page.getContent().stream()
                .map(this::syncWithRuntime)
                .map(simulationMapper::toVm)
                .toList();

        return SimulationSessionListVm.of(items, page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public List<SimulationSessionVm> getAllSessions() {
        return getSessions(null, null, null, null, 0, 0).items();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SimulationSessionVm> getActiveSessions() {
        return sessionRepository
                .findByStatusInOrderByCreatedOnDesc(List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED)).stream()
                .map(this::syncWithRuntime)
                .map(simulationMapper::toVm)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public SimulationSessionVm getSessionById(String id) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));

        return simulationMapper.toVm(syncWithRuntime(session));
    }

    @Override
    public void deleteSession(String id) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));

        boolean wasActive = session.getStatus() == SimulationStatus.RUNNING
                || session.getStatus() == SimulationStatus.PAUSED;
        String linkedFlightId = session.getFlightId();

        SimulationSessionRuntime runtime = unregisterActiveRuntime(id);
        if (runtime != null) {
            runtime.cancelFutures(true);
        }

        runInTransactionResult(() -> {
            List<SimulationEvent> events = eventRepository.findBySessionIdOrderByCreatedOnAsc(id);
            if (!events.isEmpty()) {
                eventRepository.deleteAll(events);
            }
            sessionRepository.delete(session);
            return null;
        });
        if (wasActive && linkedFlightId != null && !linkedFlightId.isBlank()) {
            flightClientService.abortFlight(linkedFlightId, "Simulation session deleted while active");
        }
        log.info("Deleted simulation session '{}'", id);
    }

    @Override
    @Transactional
    public SimulationSessionVm pauseSession(String id) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));

        if (session.getStatus() == SimulationStatus.PAUSED) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason",
                    "Simulation session is already paused");
        }
        if (session.getStatus() != SimulationStatus.RUNNING) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason",
                    "Cannot pause a " + session.getStatus().getValue()
                            + " simulation session. Only running sessions can be paused.");
        }

        SimulationSessionRuntime runtime = activeRuntimes.get(id);
        if (runtime != null) {
            runtime.lock.lock();
            try {
                runtime.status = SimulationStatus.PAUSED;
            } finally {
                runtime.lock.unlock();
            }
        }

        session.setStatus(SimulationStatus.PAUSED);
        SimulationSession saved = sessionRepository.save(session);

        recordEvent(id, "SESSION_PAUSED", null, "Simulation session temporarily paused", "LOW", null);
        log.info("Paused simulation session '{}'", id);
        return simulationMapper.toVm(saved);
    }

    @Override
    @Transactional
    public SimulationSessionVm resumeSession(String id) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));

        if (session.getStatus() == SimulationStatus.RUNNING) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason",
                    "Simulation session is already running");
        }
        if (session.getStatus() != SimulationStatus.PAUSED) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason",
                    "Cannot resume a " + session.getStatus().getValue()
                            + " simulation session. Only paused sessions can be resumed.");
        }

        SimulationSessionRuntime runtime = activeRuntimes.get(id);
        if (runtime == null) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason",
                    "No active in-memory runtime found for simulation session: " + id);
        }

        runtime.lock.lock();
        try {
            runtime.status = SimulationStatus.RUNNING;
        } finally {
            runtime.lock.unlock();
        }

        session.setStatus(SimulationStatus.RUNNING);
        SimulationSession saved = sessionRepository.save(session);

        recordEvent(id, "SESSION_RESUMED", null, "Simulation session resumed flight path", "LOW", null);
        log.info("Resumed simulation session '{}'", id);
        return simulationMapper.toVm(saved);
    }

    @Override
    @Transactional
    public SimulationSessionVm updateTimeScale(String id, Double timeScale) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));

        if (session.getStatus() != SimulationStatus.RUNNING && session.getStatus() != SimulationStatus.PAUSED) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason",
                    "Cannot update time scale on a " + session.getStatus().getValue() + " simulation session");
        }

        SimulationSessionRuntime runtime = activeRuntimes.get(id);
        if (runtime != null) {
            runtime.lock.lock();
            try {
                runtime.timeScale = timeScale;
            } finally {
                runtime.lock.unlock();
            }
        }

        session.setTimeScale(timeScale);
        SimulationSession saved = sessionRepository.save(session);

        recordEvent(id, "TIME_SCALE_CHANGED", null, "Time scale updated to " + timeScale + "x", "LOW", null);
        log.info("Updated time scale for simulation session '{}' to {}x", id, timeScale);
        return simulationMapper.toVm(saved);
    }

    @Override
    @Transactional
    public InjectScenarioResultVm injectScenario(String id, InjectScenarioVm injectVm) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));

        if (session.getStatus() != SimulationStatus.RUNNING && session.getStatus() != SimulationStatus.PAUSED) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason",
                    "Cannot inject scenario into a " + session.getStatus().getValue() + " simulation session");
        }

        EmergencyScenarioType scenario = injectVm.scenario();
        String scenarioCode = scenario.getValue();
        Map<String, Object> configMap = (injectVm.config() != null && !injectVm.config().isEmpty())
                ? Map.copyOf(injectVm.config())
                : null;
        Long durationSeconds = "c2_lost".equalsIgnoreCase(scenarioCode)
                ? extractScenarioAutoClearDurationSeconds(configMap)
                : extractDurationSeconds(configMap);
        Map<String, Object> triggerMap = extractTriggerMap(configMap);

        SimulationSessionRuntime runtime = activeRuntimes.get(id);
        boolean armedForTrigger = triggerMap != null && !triggerMap.isEmpty();
        if (runtime != null) {
            runtime.lock.lock();
            try {
                if (armedForTrigger) {
                    runtime.pendingScenario = scenarioCode;
                    runtime.pendingScenarioConfig = configMap;
                    runtime.pendingTrigger = triggerMap;
                } else {
                    activateScenarioFlags(runtime, scenarioCode, configMap, durationSeconds);
                }
            } finally {
                runtime.lock.unlock();
            }
        }

        if (!armedForTrigger) {
            session.setActiveScenario(scenarioCode);
            session.setFlightPhase("EMERGENCY");
            if ("c2_lost".equalsIgnoreCase(scenarioCode)) {
                session.setSpeed(0.0);
            }
        }
        session.setScenarioConfig(configMap);
        sessionRepository.save(session);

        String message = armedForTrigger
                ? String.format("Armed conditional emergency scenario '%s' (%s)", scenario.getDisplayName(), triggerMap)
                : String.format("Injected emergency scenario '%s' (%s)", scenario.getDisplayName(),
                        scenario.getDescription());
        SimulationEvent event = recordEvent(id, armedForTrigger ? "SCENARIO_ARMED" : "SCENARIO_INJECTED",
                scenarioCode, message, scenario.getDefaultSeverity(), configMap);

        log.warn("{} emergency scenario '{}' into session '{}' for drone '{}'",
                armedForTrigger ? "Armed" : "Injected", scenarioCode, id, session.getDroneId());

        return new InjectScenarioResultVm(true, simulationMapper.toVm(event));
    }

    @Override
    @Transactional
    public SimulationSessionVm clearScenario(String id) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));

        String previousScenario = session.getActiveScenario();

        SimulationSessionRuntime runtime = activeRuntimes.get(id);
        double restoredSpeed = session.getSpeed() != null && session.getSpeed() > 0.0 ? session.getSpeed() : 15.0;
        Double restoredBattery = session.getCurrentBattery();
        if (runtime != null) {
            runtime.lock.lock();
            try {
                runtime.activeScenario = null;
                runtime.scenarioConfig = null;
                runtime.scenarioRemainingSimSeconds = -1.0;
                runtime.pendingScenario = null;
                runtime.pendingScenarioConfig = null;
                runtime.pendingTrigger = null;
                runtime.operatorOverride = false;
                runtime.c2LostSeconds = 0.0;
                runtime.failsafeRerouteActive = false;
                runtime.ouDriftN = 0.0;
                runtime.ouDriftE = 0.0;
                if (runtime.currentBattery > 0.0) {
                    runtime.speed = runtime.cruiseSpeed;
                }
                restoredSpeed = runtime.cruiseSpeed;
                restoredBattery = runtime.currentBattery;
            } finally {
                runtime.lock.unlock();
            }
        }

        session.setActiveScenario(null);
        session.setSpeed(restoredSpeed);
        if (restoredBattery != null) {
            session.setCurrentBattery(restoredBattery);
        }
        SimulationSession saved = sessionRepository.save(session);

        recordEvent(id, "SCENARIO_CLEARED", previousScenario,
                "Emergency scenario cleared. Restored normal flight parameters.", "LOW", null);
        log.info("Cleared scenario for simulation session '{}', restored speed to {} m/s",
                id, saved.getSpeed());

        return simulationMapper.toVm(saved);
    }

    @Override
    public SimulationSessionVm stopSession(String id) {
        SimulationSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id));

        if (session.getStatus() == SimulationStatus.STOPPED) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason",
                    "Simulation session is already stopped");
        }
        if (session.getStatus() == SimulationStatus.COMPLETED) {
            throw new BadRequestException(MessageCode.INVALID_SIMULATION_STATE, "reason",
                    "Cannot stop an already completed simulation session");
        }

        SimulationSessionRuntime runtime = unregisterActiveRuntime(id);
        if (runtime != null) {
            runtime.lock.lock();
            try {
                runtime.status = SimulationStatus.STOPPED;
            } finally {
                runtime.lock.unlock();
            }
            runtime.cancelFutures(true);
        }

        SimulationSession saved = runInTransactionResult(() -> {
            session.setStatus(SimulationStatus.STOPPED);
            SimulationSession persisted = sessionRepository.save(session);
            recordEvent(id, "SESSION_STOPPED", null, "Simulation session stopped by operator", "LOW", null);
            return persisted;
        });
        if (session.getFlightId() != null && !session.getFlightId().isBlank()) {
            flightClientService.abortFlight(session.getFlightId(), "Simulation session stopped by operator");
        }
        log.info("Stopped simulation session '{}'", id);
        return simulationMapper.toVm(saved);
    }

    @Override
    public List<ScenarioCatalogVm> getScenarioCatalog() {
        return Arrays.stream(EmergencyScenarioType.values())
                .map(type -> new ScenarioCatalogVm(
                        type.getValue(),
                        type.getDisplayName(),
                        type.getDescription(),
                        type.getDefaultSeverity(),
                        getScenarioParams(type)))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<SimulationEventVm> getSessionEvents(String id) {
        if (!sessionRepository.existsById(id)) {
            throw new NotFoundException(MessageCode.SIMULATION_NOT_FOUND, "id", id);
        }
        return simulationMapper.toEventVmList(eventRepository.findBySessionIdOrderByCreatedOnAsc(id));
    }

    @Override
    public void handleFlightStarted(FlightLifecycleEvent event) {
        if (event == null || event.flightId() == null || event.flightId().isBlank()) {
            return;
        }
        String flightId = event.flightId().trim();
        ReentrantLock flightLock = acquireFlightLock(flightId);
        try {
            try {
                SimulationSessionRuntime existing = findActiveRuntime(flightId, event.droneId());
                if (existing != null) {
                    log.debug("Simulation runtime '{}' already active for flight '{}'; skipping FLIGHT_STARTED bootstrap",
                            existing.sessionId, flightId);
                    return;
                }
                if (sessionRepository.existsByFlightIdAndStatusIn(flightId,
                        List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED))) {
                    log.debug("Simulation session already active in DB for flight '{}'; skipping FLIGHT_STARTED bootstrap",
                            flightId);
                    return;
                }
                Optional<TelemetryLatestVm> latestTelOpt = safeGetLatestFlightTelemetry(flightId);
                if (isExternalHardwareActive(event.droneId(), flightId, latestTelOpt)) {
                    return;
                }

                FlightDetailVm flight = flightClientService.getFlightDetail(flightId);
                if (flight == null) {
                    log.warn("Cannot auto-start simulation on FLIGHT_STARTED: flight '{}' not found", flightId);
                    return;
                }
                if (flight.status() != null
                        && NON_SIMULATABLE_FLIGHT_STATUSES.contains(flight.status().trim().toLowerCase(Locale.ROOT))) {
                    return;
                }
                String droneId = (flight.droneId() != null && !flight.droneId().isBlank())
                        ? flight.droneId().trim()
                        : (event.droneId() != null ? event.droneId().trim() : null);
                if (droneId == null || droneId.isBlank()) {
                    return;
                }
                if (!droneId.equals(event.droneId())
                        && (safeHasActiveExternalConnection(droneId, flightId)
                                || isRecentExternalTelemetry(safeGetLatestDroneTelemetry(droneId).orElse(null), flightId))) {
                    return;
                }
                if (findActiveRuntime(flightId, droneId) != null
                        || sessionRepository.existsByDroneIdAndStatusIn(droneId,
                                List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED))) {
                    return;
                }

                List<WaypointVm> rawWaypoints = resolveWaypoints(flight);
                double totalDist = calculateTotalDistance(rawWaypoints);
                if (totalDist < 10.0) {
                    return;
                }

                double effectiveCruiseAlt = flight.cruisingAltitudeM() != null && flight.cruisingAltitudeM() > 0.0
                        ? flight.cruisingAltitudeM()
                        : resolveFirstAirborneAltitude(rawWaypoints, 50.0);
                WaypointVm rawFirst = rawWaypoints.getFirst();
                List<WaypointVm> waypoints = ensureGroundTakeoffWaypoints(
                        rawWaypoints, rawFirst.lat(), rawFirst.lon(), effectiveCruiseAlt);
                double initialHeading = resolveInitialHeading(waypoints);
                double startBattery = latestTelOpt
                        .map(TelemetryLatestVm::batteryPercentage)
                        .filter(b -> b != null && b > 0.0)
                        .orElse(100.0);
                String resolvedFlightId = flight.id() != null && !flight.id().isBlank() ? flight.id() : flightId;

                SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(
                        resolvedFlightId, 15.0, 1.0, startBattery, event.missionId(), droneId, waypoints, 1.0);
                SimulationSession entity = simulationMapper.toEntity(createVm);
                if (entity == null) {
                    return;
                }
                entity.setDroneId(droneId);
                entity.setFlightId(resolvedFlightId);
                entity.setMissionId(event.missionId());
                entity.setFlightPhase("TAKEOFF");
                entity.setTickRate(1.0);
                entity.setWaypoints(waypoints);
                entity.setStatus(SimulationStatus.RUNNING);
                entity.setSpeed(15.0);
                entity.setTimeScale(1.0);
                entity.setCurrentLat(waypoints.getFirst().lat());
                entity.setCurrentLon(waypoints.getFirst().lon());
                entity.setCurrentAlt(0.0);
                entity.setCurrentHeading(initialHeading);
                entity.setCurrentBattery(startBattery);
                entity.setTotalDistance(totalDist);

                SimulationSession saved = runInTransactionResult(() -> sessionRepository.saveAndFlush(entity));
                SimulationSessionRuntime runtime = new SimulationSessionRuntime(
                        saved,
                        waypoints,
                        extractCurrentBearerToken(),
                        flight.departureHubId(),
                        flight.arrivalHubId(),
                        effectiveCruiseAlt,
                        flight.lostC2LinkProcedure());
                runtime.currentAlt = 0.0;
                runtime.currentHeading = initialHeading;
                runtime.currentBattery = startBattery;
                runtime.lastReportedBattery = startBattery;
                runtime.takeoffClimbActive = true;

                registerActiveRuntime(runtime);
                runtime.scheduledFuture = scheduler.scheduleAtFixedRate(
                        () -> dispatchSimulationTick(runtime),
                        1000L,
                        1000L,
                        TimeUnit.MILLISECONDS);
                log.info("Auto-started VTOL simulation session '{}' for flight '{}' (drone '{}') on FLIGHT_STARTED",
                        saved.getId(), resolvedFlightId, droneId);
            } catch (Exception ex) {
                log.warn("Failed to auto-start simulation session on FLIGHT_STARTED for flight '{}': {}",
                        flightId, ex.getMessage());
            }
        } finally {
            releaseFlightLock(flightId, flightLock);
        }
    }

    @Override
    public void handleFlightTerminated(String flightId, String eventType) {
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        String normalizedFlightId = flightId.trim();
        boolean isCompleted = FlightLifecycleEvent.FLIGHT_COMPLETED.equalsIgnoreCase(eventType);
        SimulationStatus targetStatus = isCompleted ? SimulationStatus.COMPLETED : SimulationStatus.STOPPED;
        ReentrantLock flightLock = acquireFlightLock(normalizedFlightId);
        try {
            SimulationSessionRuntime indexed = activeRuntimesByFlightId.get(normalizedFlightId);
            List<SimulationSessionRuntime> matching = (indexed != null
                    && (indexed.status == SimulationStatus.RUNNING || indexed.status == SimulationStatus.PAUSED))
                            ? List.of(indexed)
                            : List.of();
            for (SimulationSessionRuntime runtime : matching) {
                unregisterActiveRuntime(runtime.sessionId);
                runtime.lock.lock();
                try {
                    runtime.status = targetStatus;
                    if (isCompleted) {
                        runtime.currentAlt = 0.0;
                        runtime.speed = 0.0;
                    }
                } finally {
                    runtime.lock.unlock();
                }
                runtime.cancelFutures(false);
                runInTransactionResult(() -> {
                    sessionRepository.findById(runtime.sessionId).ifPresent(session -> {
                        session.setStatus(targetStatus);
                        if (isCompleted) {
                            session.setFlightPhase("LANDED");
                            session.setCurrentAlt(0.0);
                            session.setSpeed(0.0);
                        }
                        sessionRepository.save(session);
                    });
                    return null;
                });
                log.info("Terminated simulation session '{}' -> {} on {} for flight '{}'",
                        runtime.sessionId, targetStatus, eventType, normalizedFlightId);
            }
        } finally {
            releaseFlightLock(normalizedFlightId, flightLock);
        }
    }

    @Override
    public void handleDroneCommand(DroneCommandEvent commandEvent) {
        if (commandEvent == null || commandEvent.commandType() == null || commandEvent.commandType().isBlank()) {
            return;
        }
        String cmdType = commandEvent.commandType().trim().toUpperCase(Locale.ROOT);
        SimulationSessionRuntime runtime = findActiveRuntime(commandEvent.flightId(), commandEvent.droneId());
        if (runtime == null) {
            BootstrapAttempt attempt = bootstrapRuntimeForCommand(commandEvent, cmdType);
            if (attempt.skippedForExternalHardware()) {
                return;
            }
            runtime = attempt.runtime();
        }
        if (runtime == null) {
            log.debug("No simulatable flight runtime available for command {} (drone={}, flight={})",
                    cmdType, commandEvent.droneId(), commandEvent.flightId());
            publishCommandAck(commandEvent.commandId(), commandEvent.droneId(), commandEvent.flightId(),
                    cmdType, "FAILED", "No active or authorized flight available for C2 simulation");
            return;
        }

        JsonNode params = parseCommandParameters(commandEvent.parameters());
        RuntimeSnapshot snapshot = null;
        String eventMessage;
        List<String> preemptedCmdIds = List.of();
        String preemptedCmdType = null;
        boolean instantCompleted = false;

        runtime.lock.lock();
        try {
            if (runtime.status != SimulationStatus.RUNNING && runtime.status != SimulationStatus.PAUSED) {
                publishCommandAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                        cmdType, "FAILED", "Simulation session has already terminated");
                return;
            }
            if ("c2_lost".equalsIgnoreCase(runtime.activeScenario)) {
                boolean isPriorityZeroSafetyBackup = commandEvent.priority() != null
                        && commandEvent.priority() == 0
                        && ("RTL".equals(cmdType) || "LAND".equals(cmdType) || "EMERGENCY_STOP".equals(cmdType));
                if (!isPriorityZeroSafetyBackup) {
                    publishCommandAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                            cmdType, "FAILED",
                            "Primary C2 uplink severed during c2_lost; routine C2 command cannot be delivered");
                    return;
                }
            }
            boolean isInstantConfigCmd = "CONFIGURE".equals(cmdType) || "SET_HOME".equals(cmdType);
            boolean sameOngoingManeuver = cmdType.equals(runtime.activeCommandType)
                    && ("RTL".equals(cmdType) || "LAND".equals(cmdType) || "TAKEOFF".equals(cmdType))
                    && extractDouble(params, "latitude", "lat") == null;
            if (!isInstantConfigCmd && !sameOngoingManeuver && !runtime.activeCommandIds.isEmpty()) {
                preemptedCmdIds = runtime.drainActiveCommandIdsExcept(commandEvent.commandId());
                preemptedCmdType = runtime.activeCommandType;
            }

            if (sameOngoingManeuver && "RTL".equals(cmdType) && runtime.rtlActive) {
                runtime.registerActiveCommand(commandEvent.commandId(), cmdType);
                eventMessage = "Joined ongoing 3D return-to-home trajectory to departure hub";
                snapshot = runtime.snapshot();
            } else switch (cmdType) {
                case "TAKEOFF" -> {
                    runtime.status = SimulationStatus.RUNNING;
                    runtime.holdingByCommand = false;
                    runtime.forcedDescentActive = false;
                    runtime.emergencyStopActive = false;
                    runtime.rtlActive = false;
                    runtime.divertLandingActive = false;
                    runtime.failsafeRerouteActive = false;
                    runtime.operatorOverride = runtime.activeScenario != null;
                    double targetClimbAlt = Math.max(runtime.defaultCruiseAlt, 20.0);
                    Double requestedAlt = extractDouble(params, "altitude", "alt", "targetAltitude");
                    if (requestedAlt != null && requestedAlt > 5.0) {
                        targetClimbAlt = requestedAlt;
                    }
                    runtime.registerActiveCommand(commandEvent.commandId(), cmdType);
                    if (runtime.currentAlt < targetClimbAlt - 1.0) {
                        runtime.takeoffClimbActive = true;
                        runtime.ackPendingOnNextTick = false;
                        List<WaypointVm> climbAndCruise = new ArrayList<>();
                        climbAndCruise.add(new WaypointVm(
                                runtime.currentLat, runtime.currentLon, runtime.currentAlt, 4.0, 0, null));

                        boolean canFollowPlannedTakeoff = requestedAlt == null
                                && runtime.originalWaypoints.size() >= 2
                                && calculateHaversineDistance(
                                        runtime.currentLat, runtime.currentLon,
                                        runtime.originalWaypoints.getFirst().lat(),
                                        runtime.originalWaypoints.getFirst().lon()) <= 5.0;

                        if (canFollowPlannedTakeoff) {
                            for (int i = 1; i < runtime.originalWaypoints.size(); i++) {
                                WaypointVm origWp = runtime.originalWaypoints.get(i);
                                double horiz = calculateHaversineDistance(
                                        runtime.currentLat, runtime.currentLon, origWp.lat(), origWp.lon());
                                if (horiz <= 2.0 && origWp.alt() <= runtime.currentAlt + 0.5) {
                                    continue;
                                }
                                climbAndCruise.add(origWp);
                            }
                        } else {
                            double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, targetClimbAlt);
                            if (runtime.currentAlt < hSafe - 0.5) {
                                climbAndCruise.add(new WaypointVm(
                                        runtime.currentLat, runtime.currentLon, hSafe, 4.0, 0, null));
                            }
                            int firstDistantIdx = -1;
                            for (int i = 0; i < runtime.originalWaypoints.size(); i++) {
                                WaypointVm wp = runtime.originalWaypoints.get(i);
                                if (calculateHaversineDistance(
                                        runtime.currentLat, runtime.currentLon, wp.lat(), wp.lon()) > 2.0) {
                                    firstDistantIdx = i;
                                    break;
                                }
                            }
                            if (firstDistantIdx >= 0 && targetClimbAlt > hSafe + 0.5) {
                                WaypointVm targetWp = runtime.originalWaypoints.get(firstDistantIdx);
                                double dist = calculateHaversineDistance(
                                        runtime.currentLat, runtime.currentLon, targetWp.lat(), targetWp.lon());
                                if (dist >= MIN_SLANT_LEG_DISTANCE_M) {
                                    double tocDist = Math.min(
                                            (targetClimbAlt - hSafe) / SLANT_CLIMB_GRADIENT, dist * 0.38);
                                    double frac = tocDist / dist;
                                    double tocLat = runtime.currentLat + frac * (targetWp.lat() - runtime.currentLat);
                                    double tocLon = runtime.currentLon + frac * (targetWp.lon() - runtime.currentLon);
                                    climbAndCruise.add(new WaypointVm(
                                            tocLat, tocLon, targetClimbAlt, runtime.cruiseSpeed, 0, null));
                                } else {
                                    climbAndCruise.add(new WaypointVm(
                                            runtime.currentLat, runtime.currentLon, targetClimbAlt, 4.0, 0, null));
                                }
                                for (int i = firstDistantIdx; i < runtime.originalWaypoints.size(); i++) {
                                    climbAndCruise.add(runtime.originalWaypoints.get(i));
                                }
                            } else {
                                climbAndCruise.add(new WaypointVm(
                                        runtime.currentLat, runtime.currentLon, targetClimbAlt, 4.0, 0, null));
                            }
                        }
                        runtime.reroutePath(climbAndCruise);
                        runtime.speed = runtime.cruiseSpeed;
                        eventMessage = String.format(Locale.US,
                                "C2 command TAKEOFF applied: two-phase ascent from %.1fm via 20m pad clearance to %.1fm cruise altitude",
                                runtime.currentAlt, targetClimbAlt);
                    } else {
                        runtime.takeoffClimbActive = false;
                        runtime.ackPendingOnNextTick = true;
                        runtime.speed = runtime.cruiseSpeed;
                        eventMessage = "C2 command TAKEOFF applied: aircraft already airborne at cruise altitude";
                    }
                }
                case "HOVER", "PAUSE" -> {
                    runtime.status = SimulationStatus.RUNNING;
                    runtime.holdingByCommand = true;
                    runtime.forcedDescentActive = false;
                    runtime.emergencyStopActive = false;
                    runtime.speed = 0.0;
                    runtime.registerActiveCommand(commandEvent.commandId(), cmdType);
                    runtime.ackPendingOnNextTick = true;
                    eventMessage = "C2 command " + cmdType + " applied: holding current 3D loiter position";
                }
                case "RESUME" -> {
                    runtime.status = SimulationStatus.RUNNING;
                    boolean wasRerouted = runtime.rtlActive || runtime.divertLandingActive || runtime.failsafeRerouteActive;
                    runtime.holdingByCommand = false;
                    runtime.forcedDescentActive = false;
                    runtime.emergencyStopActive = false;
                    runtime.failsafeRerouteActive = false;
                    runtime.takeoffClimbActive = false;
                    runtime.divertLandingActive = false;
                    runtime.targetAltitudeOverride = null;
                    runtime.operatorOverride = runtime.activeScenario != null;
                    runtime.arrivalHubId = runtime.originalArrivalHubId;
                    runtime.arrivalPadWaypoint = runtime.originalArrivalPadWaypoint;
                    if (wasRerouted) {
                        runtime.rtlActive = false;
                        runtime.rejoinOriginalRoute();
                    } else {
                        runtime.restoreOriginalWaypointsAltitude();
                    }
                    runtime.speed = runtime.cruiseSpeed;
                    runtime.registerActiveCommand(commandEvent.commandId(), cmdType);
                    runtime.ackPendingOnNextTick = true;
                    eventMessage = "C2 command RESUME applied: intercepting and resuming planned cruise trajectory";
                }
                case "LAND", "EMERGENCY_STOP" -> {
                    boolean isEstop = "EMERGENCY_STOP".equals(cmdType);
                    runtime.status = SimulationStatus.RUNNING;
                    runtime.forcedDescentActive = true;
                    runtime.emergencyStopActive = isEstop;
                    runtime.rtlActive = false;
                    runtime.divertLandingActive = false;
                    runtime.takeoffClimbActive = false;
                    runtime.failsafeRerouteActive = false;
                    runtime.operatorOverride = runtime.activeScenario != null;
                    runtime.forcedDescentRateMps = isEstop ? 8.0 : 3.5;
                    runtime.forcedDescentReason = isEstop
                            ? "Executed emergency stop motor cut / rapid failsafe descent"
                            : "Executed C2 controlled vertical landing";
                    runtime.holdingByCommand = false;
                    runtime.speed = 0.0;
                    runtime.registerActiveCommand(commandEvent.commandId(), cmdType);
                    runtime.ackPendingOnNextTick = false;
                    eventMessage = isEstop
                            ? "C2 command EMERGENCY_STOP applied: initiating rapid failsafe descent (8.0 m/s)"
                            : "C2 command LAND applied: initiating controlled vertical descent (3.5 m/s)";
                }
                case "RTL" -> {
                    runtime.status = SimulationStatus.RUNNING;
                    runtime.holdingByCommand = false;
                    runtime.forcedDescentActive = false;
                    runtime.emergencyStopActive = false;
                    runtime.takeoffClimbActive = false;
                    runtime.divertLandingActive = false;
                    runtime.failsafeRerouteActive = true;
                    runtime.rtlActive = true;
                    runtime.operatorOverride = runtime.activeScenario != null;
                    runtime.targetAltitudeOverride = null;
                    runtime.speed = runtime.cruiseSpeed;
                    Double targetLat = extractDouble(params, "latitude", "lat");
                    Double targetLon = extractDouble(params, "longitude", "lon", "lng");
                    double homeLat = targetLat != null ? targetLat : runtime.homePadWaypoint.lat();
                    double homeLon = targetLon != null ? targetLon : runtime.homePadWaypoint.lon();
                    double safeRtlAlt = Math.max(runtime.currentAlt, Math.max(runtime.defaultCruiseAlt, 40.0));

                    List<WaypointVm> customWaypoints = extractCommandWaypoints(params, safeRtlAlt, runtime.cruiseSpeed);
                    List<WaypointVm> rtlPath = !customWaypoints.isEmpty()
                            ? buildCustomRtlPath(runtime, customWaypoints, homeLat, homeLon, safeRtlAlt)
                            : buildBacktrackReturnWaypoints(runtime, homeLat, homeLon, safeRtlAlt);
                    runtime.reroutePath(rtlPath);
                    runtime.registerActiveCommand(commandEvent.commandId(), cmdType);
                    runtime.ackPendingOnNextTick = false;
                    eventMessage = String.format(Locale.US,
                            "C2 command RTL applied: executing 3D return-to-home via %.0fm AGL to [%.5f, %.5f] -> 0m touchdown",
                            safeRtlAlt, homeLat, homeLon);
                }
                case "GOTO" -> {
                    Double targetLat = extractDouble(params, "latitude", "lat");
                    Double targetLon = extractDouble(params, "longitude", "lon", "lng");
                    if (targetLat == null || targetLon == null) {
                        log.warn("Ignoring GOTO command {} without valid coordinates", commandEvent.commandId());
                        publishCommandAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                                cmdType, "FAILED", "Missing target latitude/longitude for GOTO");
                        return;
                    }
                    String targetHubId = extractString(params, "targetHubId");
                    Double targetAlt = extractDouble(params, "altitude", "alt", "targetAltitude");
                    runtime.status = SimulationStatus.RUNNING;
                    runtime.holdingByCommand = false;
                    runtime.forcedDescentActive = false;
                    runtime.emergencyStopActive = false;
                    runtime.rtlActive = false;
                    runtime.takeoffClimbActive = false;
                    runtime.failsafeRerouteActive = true;
                    runtime.operatorOverride = runtime.activeScenario != null;
                    runtime.targetAltitudeOverride = null;
                    runtime.speed = runtime.cruiseSpeed;
                    if (targetHubId != null && !targetHubId.isBlank()) {
                        runtime.arrivalHubId = targetHubId.trim();
                        runtime.arrivalPadWaypoint = new WaypointVm(targetLat, targetLon, 0.0);
                        runtime.divertLandingActive = true;
                        double requestedCruiseAlt = targetAlt != null && targetAlt > 10.0
                                ? targetAlt
                                : runtime.defaultCruiseAlt;
                        double safeAlt = Math.max(runtime.currentAlt, Math.max(requestedCruiseAlt, 40.0));
                        List<WaypointVm> customWaypoints = extractCommandWaypoints(params, safeAlt, runtime.cruiseSpeed);
                        List<WaypointVm> divertPath = !customWaypoints.isEmpty()
                                ? buildCustomRtlPath(runtime, customWaypoints, targetLat, targetLon, safeAlt)
                                : buildDirectPadApproachPath(
                                        runtime.currentLat, runtime.currentLon, runtime.currentAlt,
                                        targetLat, targetLon, safeAlt, runtime.cruiseSpeed);
                        runtime.reroutePath(divertPath);
                        eventMessage = String.format(Locale.US,
                                "C2 command GOTO applied: diverting to hub %s via %.0fm AGL [%.5f, %.5f] -> 0m touchdown",
                                runtime.arrivalHubId, safeAlt, targetLat, targetLon);
                    } else {
                        runtime.divertLandingActive = false;
                        double effectiveAlt = targetAlt != null ? targetAlt : runtime.currentAlt;
                        runtime.rerouteTo(new WaypointVm(targetLat, targetLon, effectiveAlt));
                        eventMessage = String.format(Locale.US,
                                "C2 command GOTO applied: diverting to [%.5f, %.5f, %.1fm]",
                                targetLat, targetLon, effectiveAlt);
                    }
                    runtime.registerActiveCommand(commandEvent.commandId(), cmdType);
                    runtime.ackPendingOnNextTick = false;
                }
                case "SET_ALTITUDE", "CLIMB", "DESCEND" -> {
                    Double targetAlt = extractDouble(params, "targetAltitude", "targetAltitudeM", "altitude", "alt");
                    if (targetAlt == null) {
                        if ("CLIMB".equals(cmdType)) {
                            targetAlt = Math.min(150.0, runtime.currentAlt + 30.0);
                        } else if ("DESCEND".equals(cmdType)) {
                            targetAlt = Math.max(25.0, runtime.currentAlt - 30.0);
                        } else {
                            log.warn("Ignoring SET_ALTITUDE command {} without targetAltitude",
                                    commandEvent.commandId());
                            publishCommandAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                                    cmdType, "FAILED", "Missing targetAltitude parameter");
                            return;
                        }
                    }
                    double clampedAlt = Math.max(10.0, Math.min(500.0, targetAlt));
                    runtime.status = SimulationStatus.RUNNING;
                    runtime.holdingByCommand = false;
                    runtime.forcedDescentActive = false;
                    runtime.emergencyStopActive = false;
                    runtime.targetAltitudeOverride = clampedAlt;
                    runtime.updateRemainingAirborneWaypointsAltitude(clampedAlt);
                    runtime.registerActiveCommand(commandEvent.commandId(), cmdType);
                    boolean alreadyAtTargetAlt = Math.abs(runtime.currentAlt - clampedAlt) <= 0.5;
                    if (alreadyAtTargetAlt) {
                        runtime.currentAlt = clampedAlt;
                        runtime.targetAltitudeOverride = null;
                    }
                    runtime.ackPendingOnNextTick = alreadyAtTargetAlt;
                    eventMessage = String.format(Locale.US,
                            "C2 command %s applied: adjusting target altitude to %.1fm",
                            cmdType, clampedAlt);
                }
                case "CONFIGURE" -> {
                    Double requestedSpeed = extractDouble(params, "targetSpeedMps", "cruiseSpeedMs", "speed");
                    if (requestedSpeed != null) {
                        double clampedSpeed = Math.max(2.0, Math.min(30.0, requestedSpeed));
                        double prevCruiseSpeed = runtime.cruiseSpeed;
                        runtime.cruiseSpeed = clampedSpeed;
                        for (int i = 1; i < runtime.waypoints.size(); i++) {
                            WaypointVm prevWp = runtime.waypoints.get(i - 1);
                            WaypointVm wp = runtime.waypoints.get(i);
                            double horiz = calculateHaversineDistance(prevWp.lat(), prevWp.lon(), wp.lat(), wp.lon());
                            if (horiz > 1.0 && wp.speed() != null && Math.abs(wp.speed() - prevCruiseSpeed) < 0.01) {
                                runtime.waypoints.set(i, new WaypointVm(
                                        wp.lat(), wp.lon(), wp.alt(), clampedSpeed, wp.hoverDurationSec(), wp.headingAtWaypoint()));
                            }
                        }
                        runtime.rebuildSegments();
                        boolean c2Loitering = "c2_lost".equalsIgnoreCase(runtime.activeScenario) && !runtime.failsafeRerouteActive;
                        if (!runtime.holdingByCommand && !runtime.forcedDescentActive && !c2Loitering) {
                            runtime.speed = clampedSpeed;
                        }
                        eventMessage = String.format(Locale.US,
                                "C2 command CONFIGURE applied: updated cruise speed to %.1f m/s", clampedSpeed);
                    } else {
                        eventMessage = "C2 command CONFIGURE applied: updated flight controller parameters";
                    }
                    instantCompleted = true;
                }
                case "SET_HOME" -> {
                    Double homeLat = extractDouble(params, "latitude", "lat");
                    Double homeLon = extractDouble(params, "longitude", "lon", "lng");
                    String targetHubId = extractString(params, "targetHubId");
                    boolean coordsUpdated = false;
                    if (homeLat != null && homeLon != null
                            && homeLat >= -90.0 && homeLat <= 90.0
                            && homeLon >= -180.0 && homeLon <= 180.0) {
                        runtime.homePadWaypoint = new WaypointVm(homeLat, homeLon, 0.0);
                        coordsUpdated = true;
                    }
                    if (targetHubId != null && !targetHubId.isBlank()) {
                        runtime.departureHubId = targetHubId.trim();
                    }
                    instantCompleted = true;
                    eventMessage = coordsUpdated
                            ? String.format(Locale.US, "C2 command SET_HOME applied: updated home pad to [%.5f, %.5f]",
                                    homeLat, homeLon)
                            : "C2 command SET_HOME applied: updated home hub configuration";
                }
                default -> {
                    log.debug("Simulation acknowledging non-maneuver C2 command type: {}", cmdType);
                    publishCommandAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                            cmdType, "ACKNOWLEDGED", "Configuration command acknowledged by simulator");
                    publishCommandAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                            cmdType, "COMPLETED", "Configuration command applied");
                    return;
                }
            }
            snapshot = runtime.snapshot();
        } finally {
            runtime.lock.unlock();
        }

        for (String preemptedId : preemptedCmdIds) {
            publishCommandAck(preemptedId, runtime.droneId, runtime.flightId,
                    preemptedCmdType, "CANCELLED", "Preempted by operator command " + cmdType);
        }
        publishCommandAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                cmdType, "ACKNOWLEDGED", "C2 command accepted by onboard flight controller");
        if (instantCompleted) {
            publishCommandAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                    cmdType, "COMPLETED", eventMessage);
        } else {
            publishCommandAck(commandEvent.commandId(), runtime.droneId, runtime.flightId,
                    cmdType, "EXECUTING", eventMessage);
        }

        if (snapshot != null) {
            persistRuntimeState(snapshot);
            recordEvent(runtime.sessionId, "COMMAND_EXECUTED", cmdType, eventMessage,
                    ("EMERGENCY_STOP".equals(cmdType) || "LAND".equals(cmdType)) ? "HIGH" : "MEDIUM",
                    parseCommandParametersAsMap(commandEvent.parameters()));
            log.info("Simulation session '{}' reacted to C2 command {}: {}",
                    runtime.sessionId, cmdType, eventMessage);
        }
    }

    private void publishCommandAck(String commandId, String droneId, String flightId,
            String commandType, String status, String message) {
        if (commandAckPublisher != null && commandId != null && !commandId.isBlank()) {
            commandAckPublisher.publishAck(commandId, droneId, flightId, commandType, status, message);
        }
    }

    private record BootstrapAttempt(SimulationSessionRuntime runtime, boolean skippedForExternalHardware) {
    }

    private BootstrapAttempt bootstrapRuntimeForCommand(DroneCommandEvent commandEvent, String cmdType) {
        try {
            FlightDetailVm initialFlight = null;
            String lockFlightId = null;
            if (commandEvent.flightId() != null && !commandEvent.flightId().isBlank()) {
                lockFlightId = commandEvent.flightId().trim();
            } else if (commandEvent.droneId() != null && !commandEvent.droneId().isBlank()) {
                initialFlight = flightClientService.findControllableFlightByDroneId(commandEvent.droneId().trim());
                if (initialFlight != null && initialFlight.id() != null && !initialFlight.id().isBlank()) {
                    lockFlightId = initialFlight.id().trim();
                }
            }
            if (lockFlightId == null) {
                return new BootstrapAttempt(null, false);
            }

            ReentrantLock flightLock = acquireFlightLock(lockFlightId);
            try {
                SimulationSessionRuntime existing = findActiveRuntime(lockFlightId, commandEvent.droneId());
                if (existing != null) {
                    return new BootstrapAttempt(existing, false);
                }

                Optional<TelemetryLatestVm> latestOpt = safeGetLatestFlightTelemetry(lockFlightId);
                if (isExternalHardwareActive(commandEvent.droneId(), lockFlightId, latestOpt)) {
                    return new BootstrapAttempt(null, true);
                }

                FlightDetailVm flight = initialFlight != null
                        ? initialFlight
                        : flightClientService.getFlightDetail(lockFlightId);
                if (flight == null || flight.id() == null || flight.droneId() == null || flight.droneId().isBlank()
                        || flight.status() == null) {
                    return new BootstrapAttempt(null, false);
                }
                if (!flight.droneId().equals(commandEvent.droneId())
                        && (safeHasActiveExternalConnection(flight.droneId(), lockFlightId)
                                || isRecentExternalTelemetry(safeGetLatestDroneTelemetry(flight.droneId()).orElse(null), lockFlightId))) {
                    return new BootstrapAttempt(null, true);
                }
                String fStatus = flight.status().trim().toLowerCase(Locale.ROOT);
                if ("TAKEOFF".equals(cmdType)) {
                    if ("authorized".equals(fStatus)) {
                        if (!flightClientService.startFlight(flight.id())) {
                            FlightDetailVm refreshed = flightClientService.getFlightDetail(flight.id());
                            if (refreshed == null || refreshed.status() == null
                                    || !"active".equalsIgnoreCase(refreshed.status().trim())) {
                                log.warn("Auto-attach TAKEOFF could not start authorized flight '{}'", flight.id());
                                return new BootstrapAttempt(null, false);
                            }
                            flight = refreshed;
                        }
                    } else if (!"active".equals(fStatus)) {
                        return new BootstrapAttempt(null, false);
                    }
                } else if (!"active".equals(fStatus) && !"diverted".equals(fStatus)) {
                    return new BootstrapAttempt(null, false);
                }

                existing = findActiveRuntime(flight.id(), flight.droneId());
                if (existing != null) {
                    return new BootstrapAttempt(existing, false);
                }

                List<WaypointVm> rawWaypoints = resolveWaypoints(flight);
                double totalDist = calculateTotalDistance(rawWaypoints);
                if (totalDist < 10.0) {
                    return new BootstrapAttempt(null, false);
                }

                WaypointVm rawFirst = rawWaypoints.getFirst();
                double startLat = rawFirst.lat();
                double startLon = rawFirst.lon();
                double startAlt = "TAKEOFF".equals(cmdType) ? 0.0 : rawFirst.alt();
                Double telemetryHeading = null;
                double startBattery = 100.0;

                if (!"TAKEOFF".equals(cmdType) && latestOpt.isPresent()) {
                    TelemetryLatestVm tel = latestOpt.get();
                    if (tel.latitude() != null && tel.longitude() != null) {
                        startLat = tel.latitude();
                        startLon = tel.longitude();
                    }
                    if (tel.altitude() != null && tel.altitude() > 0.0) {
                        startAlt = tel.altitude();
                    }
                    if (tel.heading() != null) {
                        telemetryHeading = tel.heading();
                    }
                    if (tel.batteryPercentage() != null && tel.batteryPercentage() > 0.0) {
                        startBattery = tel.batteryPercentage();
                    }
                }

                double effectiveCruiseAlt = flight.cruisingAltitudeM() != null && flight.cruisingAltitudeM() > 0.0
                        ? flight.cruisingAltitudeM()
                        : resolveFirstAirborneAltitude(rawWaypoints, 50.0);
                boolean startsFromGround = startAlt <= 2.0;
                List<WaypointVm> waypoints = startsFromGround
                        ? ensureGroundTakeoffWaypoints(rawWaypoints, startLat, startLon, effectiveCruiseAlt)
                        : rawWaypoints;
                if (startsFromGround) {
                    startAlt = 0.0;
                }
                double startHeading = telemetryHeading != null ? telemetryHeading : resolveInitialHeading(waypoints);

                SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(
                        flight.id(), 15.0, 1.0, startBattery, null, flight.droneId(), waypoints, 1.0);
                SimulationSession entity = simulationMapper.toEntity(createVm);
                if (entity == null) {
                    return new BootstrapAttempt(null, false);
                }
                entity.setDroneId(flight.droneId());
                entity.setFlightId(flight.id());
                entity.setFlightPhase(startsFromGround ? "TAKEOFF" : "CRUISE");
                entity.setTickRate(1.0);
                entity.setWaypoints(waypoints);
                entity.setStatus(SimulationStatus.RUNNING);
                entity.setSpeed(15.0);
                entity.setTimeScale(1.0);
                entity.setCurrentLat(startLat);
                entity.setCurrentLon(startLon);
                entity.setCurrentAlt(startAlt);
                entity.setCurrentHeading(startHeading);
                entity.setCurrentBattery(startBattery);
                entity.setTotalDistance(totalDist);

                SimulationSession saved = runInTransactionResult(() -> sessionRepository.saveAndFlush(entity));
                SimulationSessionRuntime runtime = new SimulationSessionRuntime(
                        saved,
                        waypoints,
                        extractCurrentBearerToken(),
                        flight.departureHubId(),
                        flight.arrivalHubId(),
                        effectiveCruiseAlt,
                        flight.lostC2LinkProcedure());
                runtime.currentLat = startLat;
                runtime.currentLon = startLon;
                runtime.currentAlt = startAlt;
                runtime.currentHeading = startHeading;
                runtime.currentBattery = startBattery;
                runtime.lastReportedBattery = startBattery;
                runtime.takeoffClimbActive = startsFromGround;

                SimulationSessionRuntime prev = registerActiveRuntimeIfAbsent(runtime);
                if (prev != null) {
                    return new BootstrapAttempt(prev, false);
                }
                runtime.scheduledFuture = scheduler.scheduleAtFixedRate(
                        () -> dispatchSimulationTick(runtime),
                        1000L,
                        1000L,
                        TimeUnit.MILLISECONDS);
                log.info("Auto-attached on-demand simulation runtime '{}' for flight '{}' on C2 command {}",
                        saved.getId(), flight.id(), cmdType);
                return new BootstrapAttempt(runtime, false);
            } finally {
                releaseFlightLock(lockFlightId, flightLock);
            }
        } catch (Exception ex) {
            log.warn("Failed to auto-attach simulation runtime for command {}: {}", cmdType, ex.getMessage());
            return new BootstrapAttempt(null, false);
        }
    }

    private Optional<TelemetryLatestVm> safeGetLatestFlightTelemetry(String flightId) {
        if (flightId == null || flightId.isBlank() || telemetryClientService == null) {
            return Optional.empty();
        }
        try {
            Optional<TelemetryLatestVm> result = telemetryClientService.getLatestFlightTelemetry(flightId);
            return result != null ? result : Optional.empty();
        } catch (Exception ex) {
            log.debug("Could not fetch latest telemetry for flight '{}': {}", flightId, ex.getMessage());
            return Optional.empty();
        }
    }

    private Optional<TelemetryLatestVm> safeGetLatestDroneTelemetry(String droneId) {
        if (droneId == null || droneId.isBlank() || telemetryClientService == null) {
            return Optional.empty();
        }
        try {
            Optional<TelemetryLatestVm> result = telemetryClientService.getLatestDroneTelemetry(droneId);
            return result != null ? result : Optional.empty();
        } catch (Exception ex) {
            log.debug("Could not fetch latest telemetry for drone '{}': {}", droneId, ex.getMessage());
            return Optional.empty();
        }
    }

    private boolean isExternalHardwareActive(String droneId, String flightId) {
        return isExternalHardwareActive(droneId, flightId, null);
    }

    private boolean isExternalHardwareActive(
            String droneId,
            String flightId,
            Optional<TelemetryLatestVm> preloadedFlightTel) {
        boolean hasDroneId = droneId != null && !droneId.isBlank();
        boolean hasFlightId = flightId != null && !flightId.isBlank();
        boolean canCheckConnectivity = hasDroneId && connectivityClientService != null;
        boolean canCheckTelemetry = telemetryClientService != null;

        if (hasFlightId) {
            boolean connActive;
            TelemetryLatestVm flightTel;
            if (preloadedFlightTel == null && canCheckConnectivity && canCheckTelemetry && !tickExecutor.isShutdown()) {
                SecurityContext callerContext = SecurityContextHolder.getContext();
                CompletableFuture<Boolean> connFuture = supplyVirtualWithContext(
                        () -> safeHasActiveExternalConnection(droneId, flightId), callerContext);
                CompletableFuture<TelemetryLatestVm> flightTelFuture = supplyVirtualWithContext(
                        () -> safeGetLatestFlightTelemetry(flightId).orElse(null), callerContext);
                connActive = Boolean.TRUE.equals(connFuture.join());
                flightTel = flightTelFuture.join();
            } else {
                connActive = safeHasActiveExternalConnection(droneId, flightId);
                if (connActive) {
                    return true;
                }
                flightTel = preloadedFlightTel != null
                        ? preloadedFlightTel.orElse(null)
                        : safeGetLatestFlightTelemetry(flightId).orElse(null);
            }
            if (connActive || isRecentExternalTelemetry(flightTel, flightId)) {
                return true;
            }
            if (isRecentSimulationTelemetry(flightTel)) {
                return false;
            }
            if (hasDroneId) {
                return isRecentExternalTelemetry(safeGetLatestDroneTelemetry(droneId).orElse(null), flightId);
            }
            return false;
        }

        if (hasDroneId) {
            if (canCheckConnectivity && canCheckTelemetry && !tickExecutor.isShutdown()) {
                SecurityContext callerContext = SecurityContextHolder.getContext();
                CompletableFuture<Boolean> connFuture = supplyVirtualWithContext(
                        () -> safeHasActiveExternalConnection(droneId, null), callerContext);
                CompletableFuture<TelemetryLatestVm> droneTelFuture = supplyVirtualWithContext(
                        () -> safeGetLatestDroneTelemetry(droneId).orElse(null), callerContext);
                boolean connActive = Boolean.TRUE.equals(connFuture.join());
                TelemetryLatestVm droneTel = droneTelFuture.join();
                return connActive || isRecentExternalTelemetry(droneTel, droneId);
            }
            if (safeHasActiveExternalConnection(droneId, null)) {
                return true;
            }
            return isRecentExternalTelemetry(safeGetLatestDroneTelemetry(droneId).orElse(null), droneId);
        }
        return false;
    }

    private <T> CompletableFuture<T> supplyVirtualWithContext(Supplier<T> supplier, SecurityContext callerContext) {
        try {
            return CompletableFuture.supplyAsync(() -> {
                SecurityContext previous = SecurityContextHolder.getContext();
                try {
                    if (callerContext != null) {
                        SecurityContextHolder.setContext(callerContext);
                    }
                    return supplier.get();
                } finally {
                    SecurityContextHolder.setContext(previous);
                }
            }, tickExecutor);
        } catch (RejectedExecutionException ex) {
            return CompletableFuture.completedFuture(supplier.get());
        }
    }

    private boolean isRecentSimulationTelemetry(TelemetryLatestVm tel) {
        if (tel == null || tel.timestamp() == null || tel.source() == null || tel.source().isBlank()) {
            return false;
        }
        String src = tel.source().trim();
        return ("simulation".equalsIgnoreCase(src) || "simulator".equalsIgnoreCase(src))
                && Duration.between(tel.timestamp(), ZonedDateTime.now()).abs().toSeconds() <= 15;
    }

    private boolean safeHasActiveExternalConnection(String droneId, String flightId) {
        if (droneId == null || droneId.isBlank() || connectivityClientService == null) {
            return false;
        }
        String cleanDroneId = droneId.trim();
        try {
            if (connectivityClientService.hasActiveExternalConnection(cleanDroneId)) {
                log.info("External device connection active on connectivity service for drone '{}' (flight='{}')",
                        cleanDroneId, flightId);
                return true;
            }
        } catch (Exception ex) {
            log.debug("Could not check external connectivity for drone '{}': {}", cleanDroneId, ex.getMessage());
        }
        return false;
    }

    private boolean isRecentExternalTelemetry(TelemetryLatestVm tel, String flightId) {
        if (tel == null || tel.timestamp() == null || tel.source() == null || tel.source().isBlank()) {
            return false;
        }
        String src = tel.source().trim();
        if ("simulation".equalsIgnoreCase(src) || "simulator".equalsIgnoreCase(src)) {
            return false;
        }
        if (Duration.between(tel.timestamp(), ZonedDateTime.now()).abs().toSeconds() <= 15) {
            log.info("Skipping simulation auto-bootstrap for flight '{}': active external telemetry detected (source='{}', timestamp={})",
                    flightId, src, tel.timestamp());
            return true;
        }
        return false;
    }

    private double resolveFirstAirborneAltitude(List<WaypointVm> waypoints, double fallbackAlt) {
        if (waypoints != null) {
            for (WaypointVm wp : waypoints) {
                if (wp != null && wp.alt() != null && wp.alt() >= 10.0) {
                    return wp.alt();
                }
            }
        }
        return fallbackAlt;
    }

    private List<WaypointVm> ensureGroundTakeoffWaypoints(
            List<WaypointVm> waypoints,
            double startLat,
            double startLon,
            double defaultCruiseAlt) {
        double targetClimbAlt = Math.max(resolveFirstAirborneAltitude(waypoints, defaultCruiseAlt), 20.0);
        if (waypoints.size() >= 2) {
            WaypointVm wp0 = waypoints.get(0);
            WaypointVm wp1 = waypoints.get(1);
            double horiz01 = calculateHaversineDistance(wp0.lat(), wp0.lon(), wp1.lat(), wp1.lon());
            if (horiz01 <= 2.0 && wp1.alt() != null && wp1.alt() >= 10.0) {
                List<WaypointVm> normalized = new ArrayList<>(waypoints);
                normalized.set(0, new WaypointVm(
                        wp0.lat(), wp0.lon(), 0.0,
                        wp0.speed() != null && wp0.speed() > 0.0 ? wp0.speed() : 4.0,
                        wp0.hoverDurationSec(), wp0.headingAtWaypoint()));
                normalized.set(1, new WaypointVm(
                        wp1.lat(), wp1.lon(), wp1.alt(),
                        wp1.speed() != null && wp1.speed() > 0.0 ? wp1.speed() : 4.0,
                        wp1.hoverDurationSec(), wp1.headingAtWaypoint()));
                return normalized;
            }
        }

        List<WaypointVm> result = new ArrayList<>();
        double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, targetClimbAlt);
        result.add(new WaypointVm(startLat, startLon, 0.0, 4.0, 0, null));
        result.add(new WaypointVm(startLat, startLon, hSafe, 4.0, 0, null));

        int firstAirborneIdx = -1;
        for (int i = 0; i < waypoints.size(); i++) {
            WaypointVm wp = waypoints.get(i);
            if (calculateHaversineDistance(startLat, startLon, wp.lat(), wp.lon()) > 2.0) {
                firstAirborneIdx = i;
                break;
            }
        }

        if (firstAirborneIdx >= 0 && targetClimbAlt > hSafe + 0.5) {
            WaypointVm nextWp = waypoints.get(firstAirborneIdx);
            double dist = calculateHaversineDistance(startLat, startLon, nextWp.lat(), nextWp.lon());
            if (dist >= MIN_SLANT_LEG_DISTANCE_M) {
                double tocDist = Math.min((targetClimbAlt - hSafe) / SLANT_CLIMB_GRADIENT, dist * 0.38);
                double frac = tocDist / dist;
                double tocLat = startLat + frac * (nextWp.lat() - startLat);
                double tocLon = startLon + frac * (nextWp.lon() - startLon);
                result.add(new WaypointVm(tocLat, tocLon, targetClimbAlt, null, 0, null));
            } else {
                result.add(new WaypointVm(startLat, startLon, targetClimbAlt, 4.0, 0, null));
            }
        } else if (targetClimbAlt > hSafe + 0.5) {
            result.add(new WaypointVm(startLat, startLon, targetClimbAlt, 4.0, 0, null));
        }

        for (int i = 0; i < waypoints.size(); i++) {
            WaypointVm wp = waypoints.get(i);
            if (i == 0 && calculateHaversineDistance(startLat, startLon, wp.lat(), wp.lon()) <= 2.0) {
                continue;
            }
            result.add(wp);
        }
        return result;
    }

    private double resolveInitialHeading(List<WaypointVm> waypoints) {
        if (waypoints == null || waypoints.size() < 2) {
            return 0.0;
        }
        WaypointVm first = waypoints.getFirst();
        if (first.headingAtWaypoint() != null) {
            return first.headingAtWaypoint();
        }
        for (int i = 0; i < waypoints.size() - 1; i++) {
            WaypointVm a = waypoints.get(i);
            WaypointVm b = waypoints.get(i + 1);
            if (calculateHaversineDistance(a.lat(), a.lon(), b.lat(), b.lon()) > 0.5) {
                return calculateBearing(a.lat(), a.lon(), b.lat(), b.lon());
            }
        }
        return 0.0;
    }

    void stepSessionOnce(String sessionId) {
        SimulationSessionRuntime runtime = activeRuntimes.get(sessionId);
        if (runtime != null) {
            runSimulationTick(runtime, true);
        }
    }

    void suspendScheduledTicker(String sessionId) {
        SimulationSessionRuntime runtime = activeRuntimes.get(sessionId);
        if (runtime == null) {
            return;
        }
        synchronized (runtime.tickLifecycleMonitor) {
            runtime.tickerSuspended = true;
        }
        runtime.lock.lock();
        try {
            runtime.cancelFutures(false);
            runtime.scheduledFuture = null;
        } finally {
            runtime.lock.unlock();
        }
        synchronized (runtime.tickLifecycleMonitor) {
            boolean interrupted = false;
            while (runtime.tickInFlight.get()) {
                try {
                    runtime.tickLifecycleMonitor.wait();
                } catch (InterruptedException ex) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private SimulationSessionRuntime findActiveRuntime(String flightId, String droneId) {
        if (flightId != null && !flightId.isBlank()) {
            SimulationSessionRuntime byFlight = activeRuntimesByFlightId.get(flightId);
            if (byFlight != null && activeRuntimes.get(byFlight.sessionId) == byFlight) {
                return byFlight;
            }
        }
        if (droneId != null && !droneId.isBlank()) {
            SimulationSessionRuntime byDrone = activeRuntimesByDroneId.get(droneId);
            if (byDrone != null && activeRuntimes.get(byDrone.sessionId) == byDrone) {
                return byDrone;
            }
        }
        return null;
    }

    private JsonNode parseCommandParameters(String parametersJson) {
        if (parametersJson == null || parametersJson.isBlank() || objectMapper == null) {
            return null;
        }
        try {
            return objectMapper.readTree(parametersJson);
        } catch (Exception ex) {
            log.debug("Failed to parse command parameters JSON: {}", ex.getMessage());
            return null;
        }
    }

    private Double extractDouble(JsonNode node, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String field : fieldNames) {
            JsonNode val = node.get(field);
            if (val != null && val.isNumber()) {
                return val.asDouble();
            }
            if (val != null && val.isTextual()) {
                try {
                    return Double.parseDouble(val.asText().trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    private String extractString(JsonNode node, String... fieldNames) {
        if (node == null || !node.isObject()) {
            return null;
        }
        for (String field : fieldNames) {
            JsonNode val = node.get(field);
            if (val != null && !val.isNull()) {
                String text = val.asText().trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return null;
    }

    private void activateScenarioFlags(
            SimulationSessionRuntime runtime,
            String scenarioCode,
            Map<String, Object> configMap,
            Long durationSeconds) {
        runtime.pendingScenario = null;
        runtime.pendingScenarioConfig = null;
        runtime.pendingTrigger = null;
        runtime.activeScenario = scenarioCode;
        runtime.scenarioConfig = configMap;
        runtime.scenarioRemainingSimSeconds = (durationSeconds != null && durationSeconds > 0)
                ? durationSeconds.doubleValue()
                : -1.0;
        runtime.operatorOverride = false;
        runtime.ouDriftN = 0.0;
        runtime.ouDriftE = 0.0;
        if ("c2_lost".equalsIgnoreCase(scenarioCode)) {
            runtime.c2LostSeconds = 0.0;
            runtime.failsafeRerouteActive = false;
            runtime.rtlActive = false;
            runtime.divertLandingActive = false;
            runtime.takeoffClimbActive = false;
            runtime.forcedDescentActive = false;
            runtime.emergencyStopActive = false;
            runtime.holdingByCommand = false;
            runtime.speed = 0.0;
        } else if ("motor_failure".equalsIgnoreCase(scenarioCode)) {
            runtime.takeoffClimbActive = false;
            runtime.rtlActive = false;
            runtime.divertLandingActive = false;
            runtime.forcedDescentActive = false;
            runtime.holdingByCommand = false;
        }
    }

    private double computePowerDrawWatts(
            SimulationSessionRuntime runtime,
            double horizSpeedMps,
            double vertSpeedMps,
            double altitudeM) {
        if (runtime.emergencyStopActive || "motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
            return 18.0;
        }
        if (altitudeM <= 0.5 && horizSpeedMps <= 0.5 && Math.abs(vertSpeedMps) <= 0.1) {
            return 18.0;
        }
        double basePower = horizSpeedMps > 0.5 ? (275.0 + horizSpeedMps * 6.2) : 340.0;
        double climbPower = vertSpeedMps > 0.0 ? (vertSpeedMps * 32.0) : (vertSpeedMps * 10.0);
        return Math.max(120.0, basePower + climbPower);
    }

    private Map<String, Object> parseCommandParametersAsMap(String parametersJson) {
        if (parametersJson == null || parametersJson.isBlank() || objectMapper == null) {
            return null;
        }
        try {
            return objectMapper.readValue(parametersJson, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception ex) {
            return Map.of("raw", parametersJson);
        }
    }

    private double extractDoubleParam(Map<String, Object> config, double defaultValue, String... keys) {
        if (config == null || config.isEmpty()) {
            return defaultValue;
        }
        for (String key : keys) {
            Object raw = config.get(key);
            if (raw instanceof Number num) {
                return num.doubleValue();
            }
            if (raw instanceof String str && !str.isBlank()) {
                try {
                    return Double.parseDouble(str.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return defaultValue;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractTriggerMap(Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return null;
        }
        Object raw = config.get("trigger");
        if (raw instanceof Map<?, ?> map && !map.isEmpty()) {
            return (Map<String, Object>) map;
        }
        return null;
    }

    static boolean evaluateScenarioTrigger(
            Map<String, Object> trigger,
            double elapsedSeconds,
            int currentSegment,
            double batteryLevel,
            double currentLat,
            double currentLon) {
        if (trigger == null || trigger.isEmpty()) {
            return true;
        }
        Object typeObj = trigger.get("type");
        Object valObj = trigger.get("value");
        if (!(typeObj instanceof String typeStr) || valObj == null) {
            return false;
        }
        return switch (typeStr.trim().toLowerCase(Locale.ROOT)) {
            case "time" -> {
                Double target = toNumeric(valObj);
                yield target != null && elapsedSeconds >= target;
            }
            case "waypoint" -> {
                Double target = toNumeric(valObj);
                yield target != null && currentSegment >= target.intValue();
            }
            case "battery" -> {
                Double target = toNumeric(valObj);
                yield target != null && batteryLevel <= target;
            }
            case "position" -> {
                if (valObj instanceof Map<?, ?> posMap) {
                    Double lat = toNumeric(posMap.get("lat") != null ? posMap.get("lat") : posMap.get("latitude"));
                    Double lon = toNumeric(posMap.get("lon") != null ? posMap.get("lon")
                            : (posMap.get("lng") != null ? posMap.get("lng") : posMap.get("longitude")));
                    if (lat != null && lon != null) {
                        yield calculateHaversineDistance(currentLat, currentLon, lat, lon) < 50.0;
                    }
                }
                yield false;
            }
            default -> false;
        };
    }

    private static Double toNumeric(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }

    private Long extractScenarioAutoClearDurationSeconds(Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return null;
        }
        Object raw = config.get("durationSeconds");
        if (raw == null) {
            raw = config.get("lossDurationSeconds");
        }
        return parsePositiveLong(raw);
    }

    private Long extractDurationSeconds(Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return null;
        }
        Object raw = config.get("durationSeconds");
        if (raw == null) {
            raw = config.get("lossDurationSeconds");
        }
        if (raw == null) {
            raw = config.get("reconnectionTimeoutSeconds");
        }
        return parsePositiveLong(raw);
    }

    private Long parsePositiveLong(Object raw) {
        if (raw instanceof Number num) {
            long value = num.longValue();
            return value > 0 ? value : null;
        }
        if (raw instanceof String str && !str.isBlank()) {
            try {
                long value = Long.parseLong(str.trim());
                return value > 0 ? value : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private void runSimulationTick(SimulationSessionRuntime runtime, boolean synchronousTelemetry) {
        try {
            if (runtime.status == SimulationStatus.RUNNING) {
                long nowMs = System.currentTimeMillis();
                if (nowMs - runtime.lastExternalCheckMs >= externalTakeoverCheckIntervalMs) {
                    runtime.lastExternalCheckMs = nowMs;
                    if (isExternalHardwareActive(runtime.droneId, runtime.flightId)) {
                        RuntimeSnapshot takeoverSnapshot = null;
                        runtime.lock.lock();
                        try {
                            if (runtime.status == SimulationStatus.RUNNING) {
                                runtime.status = SimulationStatus.STOPPED;
                                runtime.cancelFutures(false);
                                unregisterActiveRuntime(runtime.sessionId, runtime);
                                runtime.activeCommandIds.clear();
                                runtime.activeCommandType = null;
                                takeoverSnapshot = runtime.snapshot();
                            }
                        } finally {
                            runtime.lock.unlock();
                        }
                        if (takeoverSnapshot != null) {
                            persistRuntimeState(takeoverSnapshot);
                            recordEvent(
                                    runtime.sessionId,
                                    "EXTERNAL_HARDWARE_TAKEOVER",
                                    null,
                                    "Simulation session automatically stopped because external hardware is active for drone '"
                                            + runtime.droneId + "'",
                                    "MEDIUM",
                                    null);
                            log.info("Auto-stopped simulation session '{}' for drone '{}' (flight='{}'): external hardware takeover detected",
                                    runtime.sessionId, runtime.droneId, runtime.flightId);
                        }
                        return;
                    }
                }
            }

            TelemetryPushVm telemetryPush = null;
            RuntimeSnapshot snapshotToPersist = null;
            PendingEvent pendingEvent = null;
            PendingEvent failsafeEvent = null;
            PendingEvent scenarioClearedEvent = null;
            List<PendingAck> pendingAcks = new ArrayList<>();
            String completionLandingHubId = null;
            String terminalLog = null;

            runtime.lock.lock();
            try {
                if (runtime.status != SimulationStatus.RUNNING) {
                    return;
                }

                double timeStepSeconds = runtime.tickPeriodSec * runtime.timeScale;

                if (runtime.pendingScenario != null && runtime.pendingTrigger != null) {
                    boolean fired = evaluateScenarioTrigger(
                            runtime.pendingTrigger,
                            runtime.elapsedSimSeconds,
                            runtime.currentSegment,
                            runtime.currentBattery,
                            runtime.currentLat,
                            runtime.currentLon);
                    if (fired) {
                        String triggeredCode = runtime.pendingScenario;
                        Map<String, Object> triggeredCfg = runtime.pendingScenarioConfig;
                        Long durSec = "c2_lost".equalsIgnoreCase(triggeredCode)
                                ? extractScenarioAutoClearDurationSeconds(triggeredCfg)
                                : extractDurationSeconds(triggeredCfg);
                        activateScenarioFlags(runtime, triggeredCode, triggeredCfg, durSec);
                        snapshotToPersist = runtime.snapshot();
                        pendingEvent = new PendingEvent(
                                runtime.sessionId,
                                "SCENARIO_TRIGGERED",
                                triggeredCode,
                                "Conditional emergency scenario '" + triggeredCode + "' triggered during flight",
                                "HIGH",
                                triggeredCfg);
                    }
                }

                if (runtime.currentBattery <= 0.0) {
                    runtime.status = SimulationStatus.STOPPED;
                    runtime.cancelFutures(false);
                    unregisterActiveRuntime(runtime.sessionId);
                    snapshotToPersist = runtime.snapshot();
                    runtime.drainActiveCommandsToAcks(pendingAcks, "FAILED",
                            "Battery depleted to 0% before command completion");
                    pendingEvent = new PendingEvent(
                            runtime.sessionId,
                            "BATTERY_EXHAUSTED",
                            runtime.activeScenario,
                            "Drone battery depleted to 0.0%. Flight simulation stopped and telemetry downlink severed.",
                            "CRITICAL",
                            null);
                    terminalLog = "Simulation session '" + runtime.sessionId + "' stopped: battery depleted for drone '"
                            + runtime.droneId + "'";
                } else {
                    boolean c2Severed = "c2_lost".equalsIgnoreCase(runtime.activeScenario);
                    boolean sendTelemetry = !c2Severed && runtime.currentBattery > 0.0;

                    if (runtime.ackPendingOnNextTick && !runtime.activeCommandIds.isEmpty()) {
                        runtime.drainActiveCommandsToAcks(pendingAcks, "COMPLETED",
                                "C2 command " + runtime.activeCommandType + " active on flight controller");
                        runtime.ackPendingOnNextTick = false;
                    }

                    boolean loiteringOnC2Loss = c2Severed
                            && !runtime.failsafeRerouteActive
                            && !runtime.forcedDescentActive;

                    double segHorizSpeed = 0.0;
                    double segVertSpeed = 0.0;
                    if (runtime.forcedDescentActive) {
                        segHorizSpeed = 0.0;
                        segVertSpeed = -runtime.forcedDescentRateMps;
                    } else if ("motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
                        segHorizSpeed = Math.max(3.0, runtime.speed * Math.exp(-MOTOR_FAILURE_DRAG_K * timeStepSeconds));
                        segVertSpeed = -Math.max(1.0, extractDoubleParam(runtime.scenarioConfig, 8.0, "descentRateMps"));
                    } else if (!loiteringOnC2Loss && !runtime.holdingByCommand && runtime.remainingHoverSeconds <= 0.0
                            && runtime.currentSegment < runtime.cachedSegments.length) {
                        CachedSegment curSeg = runtime.cachedSegments[runtime.currentSegment];
                        segHorizSpeed = curSeg.horizSpeedMps();
                        segVertSpeed = curSeg.vertSpeedMps();
                    }
                    if (runtime.targetAltitudeOverride != null && !runtime.forcedDescentActive
                            && !"motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
                        double altDelta = runtime.targetAltitudeOverride - runtime.currentAlt;
                        double vertRate = altDelta >= 0.0 ? MAX_CONTROLLED_CLIMB_MPS : MAX_CONTROLLED_DESCENT_MPS;
                        segVertSpeed = Math.abs(altDelta) > 0.5 ? Math.signum(altDelta) * vertRate : 0.0;
                    }
                    runtime.lastVertSpeedMps = segVertSpeed;

                    boolean isTerminalVerticalDescent = !runtime.takeoffClimbActive
                            && !runtime.rtlActive
                            && !runtime.divertLandingActive
                            && runtime.isCurrentSegmentTerminalDescent();
                    boolean isChangingAltitude = !runtime.forcedDescentActive
                            && !runtime.rtlActive
                            && !runtime.divertLandingActive
                            && !runtime.takeoffClimbActive
                            && !"motor_failure".equalsIgnoreCase(runtime.activeScenario)
                            && !isTerminalVerticalDescent
                            && ((runtime.targetAltitudeOverride != null
                                    && Math.abs(runtime.targetAltitudeOverride - runtime.currentAlt) > 0.5)
                                || Math.abs(segVertSpeed) > 0.5);
                    String flightMode = runtime.emergencyStopActive ? "EMERGENCY_STOP"
                            : runtime.forcedDescentActive ? "LANDING"
                            : runtime.rtlActive ? "RTL"
                            : runtime.divertLandingActive ? "DIVERT"
                            : runtime.takeoffClimbActive ? "TAKEOFF"
                            : isChangingAltitude ? "ALTITUDE_CHANGE"
                            : runtime.holdingByCommand ? "LOITER"
                            : (runtime.activeScenario != null && !runtime.operatorOverride) ? "CONTINGENCY"
                            : isTerminalVerticalDescent ? "LANDING"
                            : "AUTONOMOUS";

                    double powerDrawWatts = computePowerDrawWatts(runtime, segHorizSpeed, segVertSpeed, runtime.currentAlt);

                    if (sendTelemetry) {
                        runtime.lastReportedBattery = runtime.currentBattery;
                        double effectiveLat = runtime.currentLat;
                        double effectiveLon = runtime.currentLon;
                        double effectiveAlt = runtime.currentAlt;
                        double effectiveHeading = runtime.currentHeading;
                        double effectiveSpeed = segHorizSpeed;
                        double invCosLat = runtime.getInvCosLat();

                        ThreadLocalRandom rng = ThreadLocalRandom.current();
                        double noiseNorthM = rng.nextGaussian() * 0.5;
                        double noiseEastM = rng.nextGaussian() * 0.5;
                        double noiseLat = (noiseNorthM / EARTH_RADIUS_METERS) * RAD_TO_DEG;
                        double noiseLon = (noiseEastM * invCosLat / EARTH_RADIUS_METERS) * RAD_TO_DEG;
                        double noiseAlt = runtime.currentAlt <= 0.2 ? 0.0 : rng.nextGaussian() * 0.25;
                        double noiseHeading = rng.nextGaussian() * 1.0;
                        double noiseSpeed = segHorizSpeed <= 0.1 ? 0.0 : rng.nextGaussian() * 0.1;

                        effectiveLat += noiseLat;
                        effectiveLon += noiseLon;
                        effectiveAlt = Math.max(0.0, effectiveAlt + noiseAlt);
                        effectiveHeading = (effectiveHeading + noiseHeading + 360.0) % 360.0;
                        effectiveSpeed = Math.max(0.0, effectiveSpeed + noiseSpeed);

                        if (!runtime.operatorOverride) {
                            if ("gps_failure".equalsIgnoreCase(runtime.activeScenario)) {
                                double driftMeters = Math.max(5.0, extractDoubleParam(runtime.scenarioConfig, 55.0, "driftDistanceMeters"));
                                double alpha = Math.exp(-timeStepSeconds / GPS_OU_TAU_SECONDS);
                                double sigma = driftMeters * 0.5;
                                double ouScale = sigma * Math.sqrt(Math.max(0.0, 1.0 - alpha * alpha));
                                runtime.ouDriftN = alpha * runtime.ouDriftN + ouScale * rng.nextGaussian();
                                runtime.ouDriftE = alpha * runtime.ouDriftE + ouScale * rng.nextGaussian();
                                double driftNorm = Math.hypot(runtime.ouDriftN, runtime.ouDriftE);
                                if (driftNorm > driftMeters && driftNorm > 1e-6) {
                                    double clampRatio = driftMeters / driftNorm;
                                    runtime.ouDriftN *= clampRatio;
                                    runtime.ouDriftE *= clampRatio;
                                }
                                effectiveLat += (runtime.ouDriftN / EARTH_RADIUS_METERS) * RAD_TO_DEG;
                                effectiveLon += (runtime.ouDriftE * invCosLat / EARTH_RADIUS_METERS) * RAD_TO_DEG;
                            } else if ("geofence_breach".equalsIgnoreCase(runtime.activeScenario)) {
                                double perpHeading = Math.toRadians((runtime.currentHeading + 90.0) % 360.0);
                                double driftDist = Math.max(10.0, extractDoubleParam(runtime.scenarioConfig, 75.0, "deviationMeters"));
                                effectiveLat += (driftDist * Math.cos(perpHeading) / EARTH_RADIUS_METERS) * RAD_TO_DEG;
                                effectiveLon += (driftDist * Math.sin(perpHeading) * invCosLat / EARTH_RADIUS_METERS) * RAD_TO_DEG;
                            }
                        }

                        double sigStrength = c2Severed ? 0.0
                                : Math.max(45.0, Math.min(100.0, 96.0 - (runtime.cumulativeTraveled / 2000.0)));
                        double hdop = (!runtime.operatorOverride && "gps_failure".equalsIgnoreCase(runtime.activeScenario)) ? 6.5 : 0.9;
                        int sats = (!runtime.operatorOverride && "gps_failure".equalsIgnoreCase(runtime.activeScenario)) ? 3 : 14;

                        double pitch = Math.round((-Math.min(12.0, effectiveSpeed * 0.42)
                                + Math.max(-8.0, Math.min(8.0, segVertSpeed * 1.1))) * 10.0) / 10.0;
                        double rawRollDeg = effectiveSpeed > 0.5
                                ? Math.toDegrees(Math.atan((effectiveSpeed * runtime.lastYawRateRadPerSec) / GRAVITY_MPS2))
                                : 0.0;
                        double roll = Math.round(Math.max(-25.0, Math.min(25.0, rawRollDeg)) * 10.0) / 10.0;
                        double altitudeAgl = Math.round(effectiveAlt * 10.0) / 10.0;
                        double batteryVoltage = Math.round((43.2 + (runtime.currentBattery / 100.0) * 7.2) * 100.0) / 100.0;
                        double batteryTemperature = Math.round((31.5 + (effectiveSpeed > 1.0 ? 5.2 : 1.8)
                                + ((100.0 - runtime.currentBattery) * 0.06)) * 10.0) / 10.0;
                        double batteryDischargeRate = Math.round(powerDrawWatts * 10.0) / 10.0;

                        String operationalStatus = (runtime.emergencyStopActive
                                || "motor_failure".equalsIgnoreCase(runtime.activeScenario))
                                        ? "emergency"
                                        : ((effectiveAlt <= 0.5 && effectiveSpeed <= 0.5) ? "ground" : "airborne");
                        boolean gpsDegraded = !runtime.operatorOverride
                                && "gps_failure".equalsIgnoreCase(runtime.activeScenario);
                        String horizAcc = gpsDegraded ? "HA30m" : "HA3m";
                        String vertAcc = gpsDegraded ? "VA25m" : "VA3m";

                        telemetryPush = new TelemetryPushVm(
                                runtime.droneId,
                                runtime.flightId,
                                Math.round(effectiveLat * 1e7) / 1e7,
                                Math.round(effectiveLon * 1e7) / 1e7,
                                Math.round(effectiveAlt * 10.0) / 10.0,
                                Math.round(effectiveSpeed * 10.0) / 10.0,
                                Math.round(effectiveHeading * 10.0) / 10.0,
                                pitch,
                                roll,
                                Math.round(effectiveHeading * 10.0) / 10.0,
                                Math.round(runtime.currentBattery * 10.0) / 10.0,
                                ZonedDateTime.now(),
                                Math.round(segVertSpeed * 10.0) / 10.0,
                                Math.round(sigStrength * 10.0) / 10.0,
                                hdop,
                                sats,
                                flightMode,
                                "simulation",
                                altitudeAgl,
                                batteryVoltage,
                                batteryTemperature,
                                batteryDischargeRate,
                                operationalStatus,
                                horizAcc,
                                vertAcc);
                    }

                    if (runtime.isFinished()) {
                        if ("GOTO".equals(runtime.activeCommandType) && runtime.currentAlt > 2.0
                                && !runtime.rtlActive && !runtime.divertLandingActive) {
                            runtime.holdingByCommand = true;
                            runtime.speed = 0.0;
                            WaypointVm holdPt = new WaypointVm(runtime.currentLat, runtime.currentLon, runtime.currentAlt);
                            runtime.reroutePath(List.of(holdPt, holdPt));
                            runtime.drainActiveCommandsToAcks(pendingAcks, "COMPLETED",
                                    "Reached GOTO coordinates; holding position");
                            snapshotToPersist = runtime.snapshot();
                        } else {
                            boolean wasRtl = runtime.rtlActive;
                            boolean wasDivertLanding = runtime.divertLandingActive;
                            boolean endsAtGround = !runtime.waypoints.isEmpty()
                                    && runtime.waypoints.getLast().alt() <= 1.0;
                            runtime.currentAlt = (wasRtl || wasDivertLanding || endsAtGround) ? 0.0 : runtime.currentAlt;
                            runtime.speed = 0.0;
                            runtime.status = SimulationStatus.COMPLETED;
                            runtime.cancelFutures(false);
                            unregisterActiveRuntime(runtime.sessionId);
                            snapshotToPersist = runtime.snapshot();
                            completionLandingHubId = wasRtl ? runtime.departureHubId : runtime.arrivalHubId;
                            String ackMsg = wasRtl
                                    ? "RTH touchdown completed at departure hub (0m AGL)"
                                    : (wasDivertLanding
                                            ? "Diverted landing completed at alternate hub (0m AGL)"
                                            : "Flight maneuver completed");
                            runtime.drainActiveCommandsToAcks(pendingAcks, "COMPLETED", ackMsg);
                            if (sendTelemetry) {
                                telemetryPush = buildTouchdownTelemetry(runtime);
                            }
                            String completeEventMsg = wasRtl
                                    ? "Return-to-home touchdown completed at departure hub"
                                    : (wasDivertLanding
                                            ? "Diverted landing completed at alternate hub"
                                            : "Flight simulation completed at final waypoint");
                            pendingEvent = new PendingEvent(
                                    runtime.sessionId,
                                    "SESSION_COMPLETED",
                                    null,
                                    completeEventMsg,
                                    "LOW",
                                    null);
                            terminalLog = "Simulation session '" + runtime.sessionId
                                    + (wasRtl ? "' completed RTH landing at departure hub"
                                            : (wasDivertLanding ? "' completed diverted landing at alternate hub"
                                                    : "' completed flight path successfully"));
                        }
                    } else {
                        double stepTimeSeconds = 0.0;
                        boolean crashed = false;

                        if (runtime.forcedDescentActive) {
                            runtime.speed = 0.0;
                            runtime.lastYawRateRadPerSec = 0.0;
                            runtime.currentAlt = Math.max(0.0,
                                    runtime.currentAlt - (runtime.forcedDescentRateMps * timeStepSeconds));
                            if (runtime.currentAlt <= 0.0) {
                                boolean isEstop = runtime.emergencyStopActive;
                                String landedHubId = isEstop ? null : runtime.resolveNearbyHubId(120.0);
                                runtime.status = (landedHubId != null) ? SimulationStatus.COMPLETED : SimulationStatus.STOPPED;
                                runtime.cancelFutures(false);
                                unregisterActiveRuntime(runtime.sessionId);
                                snapshotToPersist = runtime.snapshot();
                                runtime.drainActiveCommandsToAcks(pendingAcks, "COMPLETED",
                                        isEstop ? "Emergency stop touchdown completed at 0m AGL"
                                                : "Controlled vertical landing completed at 0m AGL");
                                if (sendTelemetry) {
                                    telemetryPush = buildTouchdownTelemetry(runtime);
                                }
                                if (landedHubId != null) {
                                    completionLandingHubId = landedHubId;
                                    pendingEvent = new PendingEvent(
                                            runtime.sessionId,
                                            "SESSION_COMPLETED",
                                            null,
                                            "Controlled vertical landing completed at hub (0m AGL)",
                                            "LOW",
                                            null);
                                    terminalLog = "Simulation session '" + runtime.sessionId
                                            + "' completed controlled landing at hub '" + landedHubId + "'";
                                } else {
                                    pendingEvent = new PendingEvent(
                                            runtime.sessionId,
                                            "EMERGENCY_LANDED",
                                            runtime.activeScenario,
                                            runtime.forcedDescentReason != null
                                                    ? runtime.forcedDescentReason + " - touchdown completed at alt 0m"
                                                    : "Emergency vertical landing completed at ground level",
                                            "HIGH",
                                            null);
                                    terminalLog = "Simulation session '" + runtime.sessionId
                                            + "' stopped: vertical landing completed for drone '" + runtime.droneId + "'";
                                }
                                crashed = true;
                            }
                        } else if ("motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
                            double descentRate = Math.max(1.0, extractDoubleParam(runtime.scenarioConfig, 8.0, "descentRateMps"));
                            runtime.speed = Math.max(3.0, runtime.speed * Math.exp(-MOTOR_FAILURE_DRAG_K * timeStepSeconds));
                            runtime.lastYawRateRadPerSec = 0.0;
                            double glideDist = runtime.speed * timeStepSeconds;
                            double headingRad = Math.toRadians(runtime.currentHeading);
                            double invCosLat = runtime.getInvCosLat();
                            runtime.currentLat += (glideDist * Math.cos(headingRad) / EARTH_RADIUS_METERS) * RAD_TO_DEG;
                            runtime.currentLon += (glideDist * Math.sin(headingRad) * invCosLat / EARTH_RADIUS_METERS) * RAD_TO_DEG;
                            runtime.currentAlt = Math.max(0.0, runtime.currentAlt - (descentRate * timeStepSeconds));
                            if (runtime.currentAlt <= 0.0) {
                                runtime.speed = 0.0;
                                runtime.status = SimulationStatus.STOPPED;
                                runtime.cancelFutures(false);
                                unregisterActiveRuntime(runtime.sessionId);
                                snapshotToPersist = runtime.snapshot();
                                runtime.drainActiveCommandsToAcks(pendingAcks, "FAILED",
                                        "Drone grounded due to motor failure");
                                pendingEvent = new PendingEvent(
                                        runtime.sessionId,
                                        "MOTOR_CRASH",
                                        runtime.activeScenario,
                                        "Drone reached ground after motor failure. Flight simulation stopped.",
                                        "CRITICAL",
                                        null);
                                terminalLog = "Simulation session '" + runtime.sessionId
                                        + "' stopped: drone grounded due to motor failure";
                                crashed = true;
                            }
                        }

                        if (!crashed) {
                            if (c2Severed) {
                                runtime.c2LostSeconds += timeStepSeconds;
                                double failsafeTimeoutSec = Math.max(5.0, extractDoubleParam(
                                        runtime.scenarioConfig, 25.0,
                                        "reconnectionTimeoutSeconds", "failsafeTimeoutSeconds"));
                                if (!runtime.failsafeRerouteActive && !runtime.forcedDescentActive
                                        && runtime.c2LostSeconds >= failsafeTimeoutSec) {
                                    String actionCfg = resolveOnboardFailsafeAction(runtime);
                                    if ("LAND".equals(actionCfg) || runtime.currentBattery <= 15.0) {
                                        runtime.forcedDescentActive = true;
                                        runtime.divertLandingActive = false;
                                        runtime.forcedDescentRateMps = 3.5;
                                        runtime.forcedDescentReason = "Onboard C2 link-loss failsafe vertical landing";
                                        runtime.holdingByCommand = false;
                                        runtime.speed = 0.0;
                                        failsafeEvent = new PendingEvent(
                                                runtime.sessionId,
                                                "ONBOARD_FAILSAFE_ACTIVATED",
                                                runtime.activeScenario,
                                                "Onboard autopilot activated LAND failsafe after "
                                                        + Math.round(runtime.c2LostSeconds) + "s of C2 link loss",
                                                "HIGH",
                                                null);
                                        snapshotToPersist = runtime.snapshot();
                                    } else if ("HOVER".equals(actionCfg)) {
                                        if (!runtime.holdingByCommand) {
                                            runtime.holdingByCommand = true;
                                            runtime.speed = 0.0;
                                            failsafeEvent = new PendingEvent(
                                                    runtime.sessionId,
                                                    "ONBOARD_FAILSAFE_ACTIVATED",
                                                    runtime.activeScenario,
                                                    "Onboard autopilot holding hover position (HOVER_AND_WAIT) after "
                                                            + Math.round(runtime.c2LostSeconds) + "s of C2 link loss",
                                                    "HIGH",
                                                    null);
                                            snapshotToPersist = runtime.snapshot();
                                        }
                                    } else if ("CONTINUE".equals(actionCfg)) {
                                        runtime.failsafeRerouteActive = true;
                                        runtime.holdingByCommand = false;
                                        runtime.forcedDescentActive = false;
                                        runtime.speed = runtime.cruiseSpeed;
                                        failsafeEvent = new PendingEvent(
                                                runtime.sessionId,
                                                "ONBOARD_FAILSAFE_ACTIVATED",
                                                runtime.activeScenario,
                                                "Onboard autopilot resumed planned mission corridor (CONTINUE_MISSION) after "
                                                        + Math.round(runtime.c2LostSeconds) + "s of C2 link loss",
                                                "HIGH",
                                                null);
                                        snapshotToPersist = runtime.snapshot();
                                    } else {
                                        double targetLat = runtime.homePadWaypoint.lat();
                                        double targetLon = runtime.homePadWaypoint.lon();
                                        boolean isAlternateDivert = "DIVERT".equals(actionCfg)
                                                && hasAlternateCoordinates(runtime.scenarioConfig);
                                        double safeRtlAlt = Math.max(runtime.currentAlt, Math.max(runtime.defaultCruiseAlt, 40.0));
                                        List<WaypointVm> failsafePath;
                                        if (isAlternateDivert) {
                                            targetLat = extractDoubleParam(runtime.scenarioConfig, targetLat, "alternateLat", "divertLat");
                                            targetLon = extractDoubleParam(runtime.scenarioConfig, targetLon, "alternateLon", "divertLon");
                                            runtime.divertLandingActive = true;
                                            runtime.rtlActive = false;
                                            failsafePath = buildDirectPadApproachPath(
                                                    runtime.currentLat, runtime.currentLon, runtime.currentAlt,
                                                    targetLat, targetLon, safeRtlAlt, runtime.cruiseSpeed);
                                        } else {
                                            runtime.rtlActive = true;
                                            runtime.divertLandingActive = false;
                                            failsafePath = buildBacktrackReturnWaypoints(
                                                    runtime, targetLat, targetLon, safeRtlAlt);
                                        }
                                        runtime.failsafeRerouteActive = true;
                                        runtime.holdingByCommand = false;
                                        runtime.forcedDescentActive = false;
                                        runtime.targetAltitudeOverride = null;
                                        runtime.speed = runtime.cruiseSpeed;
                                        runtime.reroutePath(failsafePath);
                                        failsafeEvent = new PendingEvent(
                                                runtime.sessionId,
                                                "ONBOARD_FAILSAFE_ACTIVATED",
                                                runtime.activeScenario,
                                                (isAlternateDivert
                                                        ? "Onboard autopilot activated alternate-hub DIVERT failsafe after "
                                                        : "Onboard autopilot activated backtrack RTL failsafe to departure hub after ")
                                                        + Math.round(runtime.c2LostSeconds) + "s of C2 link loss",
                                                "HIGH",
                                                null);
                                        snapshotToPersist = runtime.snapshot();
                                    }
                                }
                            }

                            loiteringOnC2Loss = c2Severed
                                    && !runtime.failsafeRerouteActive
                                    && !runtime.forcedDescentActive;

                            if (loiteringOnC2Loss || runtime.holdingByCommand || runtime.forcedDescentActive) {
                                runtime.speed = 0.0;
                                stepTimeSeconds = 0.0;
                            } else if (runtime.remainingHoverSeconds > 0.0) {
                                runtime.speed = 0.0;
                                stepTimeSeconds = 0.0;
                                runtime.remainingHoverSeconds = Math.max(0.0, runtime.remainingHoverSeconds - timeStepSeconds);
                            } else if (!"motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
                                double targetSpeed = runtime.targetSpeedForCurrentSegment();
                                if (runtime.currentBattery > 0.0) {
                                    runtime.speed = targetSpeed;
                                    stepTimeSeconds = timeStepSeconds;
                                }
                            }

                            if ("battery_drain".equalsIgnoreCase(runtime.activeScenario)) {
                                double drainRate = Math.max(0.5, extractDoubleParam(
                                        runtime.scenarioConfig, 5.0, "dischargeRatePerSecond", "dischargeRate"));
                                double targetRemaining = Math.max(0.0, extractDoubleParam(
                                        runtime.scenarioConfig, 0.0, "targetRemainingPercent"));
                                double floor = Math.min(targetRemaining, runtime.currentBattery);
                                runtime.currentBattery = Math.max(floor, runtime.currentBattery - (drainRate * timeStepSeconds));
                            } else {
                                double deltaSocPct = (powerDrawWatts * (timeStepSeconds / 3600.0) / BATTERY_CAPACITY_WH) * 100.0;
                                runtime.currentBattery = Math.max(0.0, runtime.currentBattery - deltaSocPct);
                            }
                            if (runtime.currentBattery <= 5.0) {
                                runtime.currentAlt = Math.max(0.0, runtime.currentAlt - (3.0 * timeStepSeconds));
                                if (runtime.currentAlt <= 0.0) {
                                    runtime.speed = 0.0;
                                }
                            } else if (runtime.targetAltitudeOverride != null && !runtime.forcedDescentActive
                                     && !"motor_failure".equalsIgnoreCase(runtime.activeScenario)) {
                                double delta = runtime.targetAltitudeOverride - runtime.currentAlt;
                                double vertRate = delta >= 0.0 ? MAX_CONTROLLED_CLIMB_MPS : MAX_CONTROLLED_DESCENT_MPS;
                                double maxStep = vertRate * timeStepSeconds;
                                if (Math.abs(delta) <= maxStep) {
                                    double reachedAlt = runtime.targetAltitudeOverride;
                                    runtime.currentAlt = reachedAlt;
                                    runtime.targetAltitudeOverride = null;
                                    if (runtime.currentSegment == 0 && runtime.hasGroundTakeoffFirstSeg) {
                                        runtime.currentSegment = 1;
                                        runtime.distanceInSegment = 0.0;
                                    }
                                    snapshotToPersist = runtime.snapshot();
                                    if ("SET_ALTITUDE".equals(runtime.activeCommandType)
                                            || "CLIMB".equals(runtime.activeCommandType)
                                            || "DESCEND".equals(runtime.activeCommandType)) {
                                        runtime.drainActiveCommandsToAcks(pendingAcks, "COMPLETED",
                                                "Reached commanded altitude " + reachedAlt + "m");
                                    }
                                } else {
                                    runtime.currentAlt += Math.signum(delta) * maxStep;
                                }
                            }

                            if (runtime.currentBattery <= 0.0
                                    || (runtime.currentBattery <= 5.0 && runtime.currentAlt <= 0.0)) {
                                runtime.status = SimulationStatus.STOPPED;
                                runtime.cancelFutures(false);
                                unregisterActiveRuntime(runtime.sessionId);
                                snapshotToPersist = runtime.snapshot();
                                runtime.drainActiveCommandsToAcks(pendingAcks, "FAILED",
                                        "Battery exhausted before completing command");
                                pendingEvent = new PendingEvent(
                                        runtime.sessionId,
                                        "BATTERY_EXHAUSTED",
                                        runtime.activeScenario,
                                        "Drone battery depleted to 0.0%. Flight simulation stopped and telemetry downlink severed.",
                                        "CRITICAL",
                                        null);
                                terminalLog = "Simulation session '" + runtime.sessionId
                                        + "' stopped: battery depleted for drone '" + runtime.droneId + "'";
                            } else {
                                int prevSegment = runtime.currentSegment;
                                runtime.advance(stepTimeSeconds);
                                if (runtime.takeoffClimbActive
                                        && (runtime.currentSegment >= runtime.takeoffClimbEndSegment
                                                || runtime.currentAlt >= runtime.takeoffClimbTargetAlt - 0.5)) {
                                    runtime.takeoffClimbActive = false;
                                    snapshotToPersist = runtime.snapshot();
                                    if ("TAKEOFF".equals(runtime.activeCommandType)) {
                                        runtime.drainActiveCommandsToAcks(pendingAcks, "COMPLETED",
                                                "Takeoff climb completed; transitioning to autonomous cruise");
                                    }
                                }
                                runtime.elapsedSimSeconds += timeStepSeconds;
                                runtime.tickCount++;
                                if (runtime.activeScenario != null && runtime.scenarioRemainingSimSeconds > 0.0) {
                                    runtime.scenarioRemainingSimSeconds -= timeStepSeconds;
                                    if (runtime.scenarioRemainingSimSeconds <= 0.0) {
                                        String expiredScenario = runtime.activeScenario;
                                        runtime.activeScenario = null;
                                        runtime.scenarioConfig = null;
                                        runtime.scenarioRemainingSimSeconds = -1.0;
                                        runtime.c2LostSeconds = 0.0;
                                        runtime.failsafeRerouteActive = false;
                                        runtime.ouDriftN = 0.0;
                                        runtime.ouDriftE = 0.0;
                                        if (runtime.currentBattery > 0.0) {
                                            runtime.speed = runtime.cruiseSpeed;
                                        }
                                        snapshotToPersist = runtime.snapshot();
                                        scenarioClearedEvent = new PendingEvent(
                                                runtime.sessionId,
                                                "SCENARIO_CLEARED",
                                                expiredScenario,
                                                "Emergency scenario duration elapsed. Restored normal flight parameters.",
                                                "LOW",
                                                null);
                                    }
                                }
                                if (runtime.tickCount % 5 == 0 || runtime.currentSegment != prevSegment) {
                                    snapshotToPersist = runtime.snapshot();
                                }
                            }
                        }
                    }
                }
            } finally {
                runtime.lock.unlock();
            }

            String effectiveToken = resolveRuntimeBearerToken(runtime);
            if (telemetryPush != null) {
                enqueueOrPushTelemetry(telemetryPush, effectiveToken, synchronousTelemetry);
            }
            for (PendingAck ack : pendingAcks) {
                publishCommandAck(
                        ack.commandId(),
                        ack.droneId(),
                        ack.flightId(),
                        ack.commandType(),
                        ack.status(),
                        ack.message());
            }
            if (snapshotToPersist != null) {
                persistRuntimeState(snapshotToPersist);
            }
            if (failsafeEvent != null) {
                recordEvent(
                        failsafeEvent.sessionId(),
                        failsafeEvent.eventType(),
                        failsafeEvent.scenario(),
                        failsafeEvent.message(),
                        failsafeEvent.severity(),
                        failsafeEvent.configJson());
            }
            if (scenarioClearedEvent != null) {
                recordEvent(
                        scenarioClearedEvent.sessionId(),
                        scenarioClearedEvent.eventType(),
                        scenarioClearedEvent.scenario(),
                        scenarioClearedEvent.message(),
                        scenarioClearedEvent.severity(),
                        scenarioClearedEvent.configJson());
                log.info("Auto-cleared scenario '{}' for simulation session '{}' after configured simulation duration",
                        scenarioClearedEvent.scenario(), scenarioClearedEvent.sessionId());
            }
            if (pendingEvent != null) {
                recordEvent(
                        pendingEvent.sessionId(),
                        pendingEvent.eventType(),
                        pendingEvent.scenario(),
                        pendingEvent.message(),
                        pendingEvent.severity(),
                        pendingEvent.configJson());
                if ("SESSION_COMPLETED".equals(pendingEvent.eventType()) && runtime.flightId != null) {
                    if (completionLandingHubId != null && !completionLandingHubId.isBlank()) {
                        flightClientService.completeFlight(runtime.flightId, completionLandingHubId, effectiveToken);
                    } else if (effectiveToken != null && !effectiveToken.isBlank()) {
                        flightClientService.completeFlight(runtime.flightId, effectiveToken);
                    } else {
                        flightClientService.completeFlight(runtime.flightId);
                    }
                } else if (("MOTOR_CRASH".equals(pendingEvent.eventType())
                        || "BATTERY_EXHAUSTED".equals(pendingEvent.eventType())
                        || "EMERGENCY_LANDED".equals(pendingEvent.eventType()))
                        && runtime.flightId != null) {
                    if (effectiveToken != null && !effectiveToken.isBlank()) {
                        flightClientService.abortFlight(runtime.flightId, pendingEvent.message(), effectiveToken);
                    } else {
                        flightClientService.abortFlight(runtime.flightId, pendingEvent.message());
                    }
                }
                if (terminalLog != null) {
                    if ("CRITICAL".equals(pendingEvent.severity())) {
                        log.warn(terminalLog);
                    } else {
                        log.info(terminalLog);
                    }
                }
            }
        } catch (Exception ex) {
            log.error("Error in simulation tick for session '{}': {}", runtime.sessionId, ex.getMessage(), ex);
        }
    }

    private TelemetryPushVm buildTouchdownTelemetry(SimulationSessionRuntime runtime) {
        double batteryVoltage = Math.round((43.2 + (runtime.currentBattery / 100.0) * 7.2) * 100.0) / 100.0;
        double batteryTemperature = Math.round((31.5 + 1.8 + ((100.0 - runtime.currentBattery) * 0.06)) * 10.0) / 10.0;
        return new TelemetryPushVm(
                runtime.droneId,
                runtime.flightId,
                Math.round(runtime.currentLat * 1e7) / 1e7,
                Math.round(runtime.currentLon * 1e7) / 1e7,
                0.0,
                0.0,
                Math.round(runtime.currentHeading * 10.0) / 10.0,
                0.0,
                0.0,
                Math.round(runtime.currentHeading * 10.0) / 10.0,
                Math.round(runtime.currentBattery * 10.0) / 10.0,
                ZonedDateTime.now(),
                0.0,
                96.0,
                0.9,
                14,
                "LANDED",
                "simulation",
                0.0,
                batteryVoltage,
                batteryTemperature,
                18.0,
                "ground",
                "HA3m",
                "VA3m");
    }

    private String resolveOnboardFailsafeAction(SimulationSessionRuntime runtime) {
        if (runtime.scenarioConfig != null
                && runtime.scenarioConfig.get("failsafeAction") instanceof String s
                && !s.isBlank()) {
            return s.trim().toUpperCase(Locale.ROOT);
        }
        String proc = runtime.lostC2LinkProcedure;
        if (proc == null || proc.isBlank()) {
            return "RTL";
        }
        return switch (proc.trim().toLowerCase(Locale.ROOT)) {
            case "land_immediately", "land" -> "LAND";
            case "hover_and_wait", "hover" -> "HOVER";
            case "continue_mission", "continue" -> "CONTINUE";
            case "divert_to_alternate", "divert" -> "DIVERT";
            default -> "RTL";
        };
    }

    private static boolean hasAlternateCoordinates(Map<String, Object> config) {
        if (config == null) {
            return false;
        }
        return (config.get("alternateLat") instanceof Number || config.get("divertLat") instanceof Number)
                && (config.get("alternateLon") instanceof Number || config.get("divertLon") instanceof Number);
    }

    private List<WaypointVm> extractCommandWaypoints(JsonNode params, double fallbackAlt, double cruiseSpeed) {
        if (params == null || !params.has("waypoints") || !params.get("waypoints").isArray()) {
            return List.of();
        }
        List<WaypointVm> result = new ArrayList<>();
        for (JsonNode item : params.get("waypoints")) {
            if (item == null) {
                continue;
            }
            if (item.isArray() && item.size() >= 2 && item.get(0).isNumber() && item.get(1).isNumber()) {
                double lon = item.get(0).asDouble();
                double lat = item.get(1).asDouble();
                double alt = (item.size() >= 3 && item.get(2).isNumber()) ? item.get(2).asDouble() : fallbackAlt;
                result.add(new WaypointVm(lat, lon, alt, cruiseSpeed, 0, null));
            } else if (item.isObject()) {
                Double lat = extractDouble(item, "latitude", "lat");
                Double lon = extractDouble(item, "longitude", "lon", "lng");
                Double alt = extractDouble(item, "altitude", "alt");
                if (lat != null && lon != null) {
                    result.add(new WaypointVm(lat, lon, alt != null ? alt : fallbackAlt, cruiseSpeed, 0, null));
                }
            }
        }
        return result;
    }

    private List<WaypointVm> buildCustomRtlPath(
            SimulationSessionRuntime runtime,
            List<WaypointVm> customWaypoints,
            double homeLat,
            double homeLon,
            double safeRtlAlt) {
        boolean includesTouchdown = !customWaypoints.isEmpty()
                && customWaypoints.getLast().alt() != null
                && customWaypoints.getLast().alt() <= 2.0
                && calculateHaversineDistance(
                        customWaypoints.getLast().lat(), customWaypoints.getLast().lon(), homeLat, homeLon) <= 30.0;

        List<WaypointVm> path = new ArrayList<>();
        path.add(new WaypointVm(runtime.currentLat, runtime.currentLon, runtime.currentAlt));
        for (int i = 0; i < customWaypoints.size(); i++) {
            WaypointVm wp = customWaypoints.get(i);
            double wpAlt = wp.alt() != null
                    ? (includesTouchdown || wp.alt() > 1.0 ? Math.max(0.0, wp.alt()) : safeRtlAlt)
                    : safeRtlAlt;
            WaypointVm prev = path.getLast();
            double legHorizM = calculateHaversineDistance(prev.lat(), prev.lon(), wp.lat(), wp.lon());
            double prevAlt = prev.alt() != null ? prev.alt() : runtime.currentAlt;
            if (legHorizM <= 5.0 && Math.abs(wpAlt - prevAlt) <= 1.0) {
                continue;
            }
            double legSpeed = runtime.cruiseSpeed;
            if (legHorizM <= 5.0) {
                legSpeed = wpAlt < prevAlt ? MAX_CONTROLLED_DESCENT_MPS : MAX_CONTROLLED_CLIMB_MPS;
            }
            path.add(new WaypointVm(wp.lat(), wp.lon(), wpAlt, legSpeed, 0, null));
        }

        if (includesTouchdown) {
            return path;
        }

        WaypointVm last = path.getLast();
        double padApproachAlt = last.alt() != null && last.alt() > TAKEOFF_SAFE_CLEARANCE_M + 1.0
                ? last.alt()
                : safeRtlAlt;
        if (path.size() >= 2
                && calculateHaversineDistance(last.lat(), last.lon(), homeLat, homeLon) <= 15.0) {
            WaypointVm prev = path.get(path.size() - 2);
            if (calculateHaversineDistance(prev.lat(), prev.lon(), homeLat, homeLon) >= MIN_SLANT_LEG_DISTANCE_M) {
                path.removeLast();
            }
        }
        appendTwoPhasePadLanding(path, homeLat, homeLon, padApproachAlt, runtime.cruiseSpeed, false);
        return path;
    }

    private List<WaypointVm> buildBacktrackReturnWaypoints(
            SimulationSessionRuntime runtime,
            double homeLat,
            double homeLon,
            double safeRtlAlt) {
        boolean returningToOriginPad = runtime.originWaypoint != null
                && calculateHaversineDistance(
                        homeLat, homeLon, runtime.originWaypoint.lat(), runtime.originWaypoint.lon()) <= 30.0;
        boolean hasPlannedBacktrack = returningToOriginPad
                && runtime.originalWaypoints != null
                && runtime.originalWaypoints.size() >= 3;
        List<WaypointVm> path = new ArrayList<>();
        path.add(new WaypointVm(runtime.currentLat, runtime.currentLon, runtime.currentAlt));

        double horizToHome = calculateHaversineDistance(runtime.currentLat, runtime.currentLon, homeLat, homeLon);
        boolean onInitialClimbSlant = false;
        if (horizToHome > 15.0) {
            int bestSegIdx = -1;
            if (hasPlannedBacktrack) {
                double bestSegDistSq = Double.MAX_VALUE;
                double cosLat = Math.max(1e-6, Math.cos(Math.toRadians(runtime.currentLat)));
                double lonScale = 111320.0 * cosLat;
                for (int i = 0; i < runtime.originalWaypoints.size() - 1; i++) {
                    WaypointVm a = runtime.originalWaypoints.get(i);
                    WaypointVm b = runtime.originalWaypoints.get(i + 1);
                    double ax = (a.lon() - runtime.currentLon) * lonScale;
                    double ay = (a.lat() - runtime.currentLat) * 111320.0;
                    double bx = (b.lon() - runtime.currentLon) * lonScale;
                    double by = (b.lat() - runtime.currentLat) * 111320.0;
                    double dx = bx - ax;
                    double dy = by - ay;
                    double lenSq = dx * dx + dy * dy;
                    if (lenSq <= 4.0) {
                        continue;
                    }
                    double t = Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / lenSq));
                    double px = ax + t * dx;
                    double py = ay + t * dy;
                    double distSq = px * px + py * py;
                    if (distSq < bestSegDistSq) {
                        bestSegDistSq = distSq;
                        bestSegIdx = i;
                    }
                }
                onInitialClimbSlant = bestSegIdx <= 1 && runtime.currentAlt >= TAKEOFF_SAFE_CLEARANCE_M;
            }
            if (!onInitialClimbSlant && runtime.currentAlt < safeRtlAlt - 1.0) {
                path.add(new WaypointVm(runtime.currentLat, runtime.currentLon, safeRtlAlt, 4.0, 0, null));
            }
            if (hasPlannedBacktrack) {
                int maxPassedIdx = bestSegIdx >= 0 ? bestSegIdx : runtime.originalWaypoints.size() - 2;
                for (int i = maxPassedIdx; i >= 1; i--) {
                    WaypointVm wp = runtime.originalWaypoints.get(i);
                    double distFromCur = calculateHaversineDistance(
                            runtime.currentLat, runtime.currentLon, wp.lat(), wp.lon());
                    double distFromHome = calculateHaversineDistance(wp.lat(), wp.lon(), homeLat, homeLon);
                    if (distFromCur > 5.0 && distFromHome > 25.0) {
                        double legAlt = Math.max(wp.alt() != null ? wp.alt() : safeRtlAlt, safeRtlAlt);
                        WaypointVm prevAdded = path.getLast();
                        if (calculateHaversineDistance(prevAdded.lat(), prevAdded.lon(), wp.lat(), wp.lon()) > 5.0) {
                            path.add(new WaypointVm(wp.lat(), wp.lon(), legAlt, runtime.cruiseSpeed, 0, null));
                        }
                    }
                }
            }
        }

        double approachAlt = horizToHome > 15.0 && !onInitialClimbSlant
                ? (path.getLast().alt() != null ? Math.max(path.getLast().alt(), safeRtlAlt) : safeRtlAlt)
                : runtime.currentAlt;
        appendTwoPhasePadLanding(path, homeLat, homeLon, approachAlt, runtime.cruiseSpeed, hasPlannedBacktrack);
        return path;
    }

    private List<WaypointVm> buildDirectPadApproachPath(
            double startLat,
            double startLon,
            double startAlt,
            double padLat,
            double padLon,
            double safeAlt,
            double cruiseSpeed) {
        List<WaypointVm> path = new ArrayList<>();
        path.add(new WaypointVm(startLat, startLon, startAlt));
        double horizToPad = calculateHaversineDistance(startLat, startLon, padLat, padLon);
        if (horizToPad > 15.0 && startAlt < safeAlt - 1.0) {
            path.add(new WaypointVm(startLat, startLon, safeAlt, MAX_CONTROLLED_CLIMB_MPS, 0, null));
        }
        double approachAlt = horizToPad > 15.0 ? Math.max(startAlt, safeAlt) : startAlt;
        appendTwoPhasePadLanding(path, padLat, padLon, approachAlt, cruiseSpeed, false);
        return path;
    }

    private void appendTwoPhasePadLanding(
            List<WaypointVm> path,
            double padLat,
            double padLon,
            double approachAlt,
            double cruiseSpeed,
            boolean followPlannedSlant) {
        WaypointVm last = path.getLast();
        double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, approachAlt);
        double horizToPad = calculateHaversineDistance(last.lat(), last.lon(), padLat, padLon);
        if (horizToPad >= MIN_SLANT_LEG_DISTANCE_M && approachAlt > hSafe + 0.5) {
            double desiredSlantM = (approachAlt - hSafe) / SLANT_CLIMB_GRADIENT;
            if (horizToPad > desiredSlantM + 5.0) {
                double fracFromPad = desiredSlantM / horizToPad;
                double todLat = padLat + fracFromPad * (last.lat() - padLat);
                double todLon = padLon + fracFromPad * (last.lon() - padLon);
                if (calculateHaversineDistance(last.lat(), last.lon(), todLat, todLon) > 2.0) {
                    path.add(new WaypointVm(todLat, todLon, approachAlt, cruiseSpeed, 0, null));
                }
            }
            path.add(new WaypointVm(padLat, padLon, hSafe, cruiseSpeed, 0, null));
            path.add(new WaypointVm(padLat, padLon, 0.0, MAX_CONTROLLED_DESCENT_MPS, 0, null));
            return;
        }
        if (horizToPad > 2.0) {
            path.add(new WaypointVm(padLat, padLon, approachAlt, cruiseSpeed, 0, null));
        }
        if (approachAlt > TAKEOFF_SAFE_CLEARANCE_M + 1.0) {
            path.add(new WaypointVm(padLat, padLon, TAKEOFF_SAFE_CLEARANCE_M, MAX_CONTROLLED_DESCENT_MPS, 0, null));
        }
        path.add(new WaypointVm(padLat, padLon, 0.0, MAX_CONTROLLED_DESCENT_MPS, 0, null));
    }

    private String resolveRuntimeBearerToken(SimulationSessionRuntime runtime) {
        if (systemTokenService != null) {
            String sysToken = systemTokenService.getSystemToken();
            if (sysToken != null && !sysToken.isBlank()) {
                return sysToken;
            }
        }
        return runtime != null ? runtime.bearerToken : null;
    }

    private <T> T runInTransactionResult(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }

    private void persistRuntimeState(RuntimeSnapshot snapshot) {
        boolean isTerminal = snapshot.status() == SimulationStatus.COMPLETED
                || snapshot.status() == SimulationStatus.STOPPED;
        int maxAttempts = isTerminal ? 2 : 1;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                runInTransactionResult(() -> {
                    sessionRepository.findById(snapshot.sessionId()).ifPresent(s -> {
                        s.setStatus(snapshot.status());
                        boolean isC2Loitering = "c2_lost".equalsIgnoreCase(snapshot.activeScenario())
                                && !snapshot.failsafeRerouteActive();
                        s.setSpeed(isC2Loitering ? 0.0 : snapshot.speed());
                        s.setTimeScale(snapshot.timeScale());
                        s.setCurrentLat(snapshot.currentLat());
                        s.setCurrentLon(snapshot.currentLon());
                        s.setCurrentAlt(snapshot.currentAlt());
                        s.setCurrentHeading(snapshot.currentHeading());
                        s.setCurrentBattery("c2_lost".equalsIgnoreCase(snapshot.activeScenario())
                                ? snapshot.lastReportedBattery()
                                : snapshot.currentBattery());
                        s.setProgress(snapshot.progress());
                        s.setTraveledDistance(snapshot.cumulativeTraveled());
                        s.setCurrentSegment(snapshot.currentSegment());
                        s.setActiveScenario(snapshot.activeScenario());
                        s.setFlightPhase(computeFlightPhase(snapshot));
                        sessionRepository.save(s);
                    });
                    return null;
                });
                return;
            } catch (OptimisticLockingFailureException ex) {
                if (attempt < maxAttempts) {
                    log.debug("Retrying terminal simulation state save after optimistic lock conflict for '{}'",
                            snapshot.sessionId());
                } else {
                    log.warn("Optimistic lock conflict persisting simulation state for session '{}': {}",
                            snapshot.sessionId(), ex.getMessage());
                }
            } catch (Exception ex) {
                log.warn("Failed to persist simulation state for session '{}': {}",
                        snapshot.sessionId(), ex.getMessage());
                return;
            }
        }
    }

    static String computeFlightPhase(RuntimeSnapshot snapshot) {
        if (snapshot.status() == SimulationStatus.COMPLETED) {
            return "LANDED";
        }
        if (snapshot.activeScenario() != null) {
            return "EMERGENCY";
        }
        if (snapshot.takeoffClimbActive()) {
            return "TAKEOFF";
        }
        if (snapshot.forcedDescentActive() || snapshot.terminalDescentActive()) {
            return "LANDING";
        }
        if (snapshot.holdingByCommand()
                || (snapshot.speed() <= 0.1 && Math.abs(snapshot.verticalSpeed()) <= 0.1)) {
            return "HOVER";
        }
        if (snapshot.verticalSpeed() > 0.5) {
            return "CLIMB";
        }
        if (snapshot.verticalSpeed() < -0.5) {
            return "DESCENT";
        }
        return "CRUISE";
    }

    private SimulationSession syncWithRuntime(SimulationSession session) {
        SimulationSessionRuntime runtime = activeRuntimes.get(session.getId());
        if (runtime == null) {
            return session;
        }
        RuntimeSnapshot snapshot;
        runtime.lock.lock();
        try {
            snapshot = runtime.snapshot();
        } finally {
            runtime.lock.unlock();
        }

        boolean isC2Loitering = "c2_lost".equalsIgnoreCase(snapshot.activeScenario())
                && !snapshot.failsafeRerouteActive();
        SimulationSession detachedCopy = simulationMapper.copyWithRuntime(
                session,
                snapshot.status(),
                isC2Loitering ? 0.0 : snapshot.speed(),
                snapshot.timeScale(),
                snapshot.currentLat(),
                snapshot.currentLon(),
                snapshot.currentAlt(),
                snapshot.currentHeading(),
                "c2_lost".equalsIgnoreCase(snapshot.activeScenario())
                        ? snapshot.lastReportedBattery()
                        : snapshot.currentBattery(),
                snapshot.progress(),
                snapshot.cumulativeTraveled(),
                snapshot.currentSegment(),
                snapshot.activeScenario());
        return detachedCopy != null ? detachedCopy : session;
    }

    private SimulationEvent recordEvent(String sessionId, String eventType, String scenario, String message,
            String severity, Map<String, Object> configJson) {
        SimulationEvent event = simulationMapper.toEventEntity(
                sessionId,
                eventType,
                scenario,
                message,
                severity,
                configJson);
        return eventRepository.save(event);
    }

    private List<WaypointVm> resolveWaypoints(FlightDetailVm flight) {
        if (flight != null) {
            if (flight.plannedRoute() != null && flight.plannedRoute().coordinates() != null
                    && flight.plannedRoute().coordinates().size() >= 2) {
                double defaultAlt = flight.cruisingAltitudeM() != null ? flight.cruisingAltitudeM() : 50.0;
                List<WaypointVm> structuredWps = flight.waypoints() != null ? flight.waypoints() : List.of();
                List<WaypointVm> extracted = new ArrayList<>();
                for (List<Double> coord : flight.plannedRoute().coordinates()) {
                    if (coord != null && coord.size() >= 2) {
                        double lon = coord.get(0);
                        double lat = coord.get(1);
                        double alt = coord.size() > 2 && coord.get(2) != null ? coord.get(2) : defaultAlt;
                        WaypointVm matched = findMatchingStructuredWaypoint(lat, lon, structuredWps);
                        extracted.add(new WaypointVm(
                                lat,
                                lon,
                                alt,
                                matched != null ? matched.speed() : null,
                                matched != null && matched.hoverDurationSec() != null ? matched.hoverDurationSec() : 0,
                                matched != null ? matched.headingAtWaypoint() : null));
                    }
                }
                if (extracted.size() >= 2) {
                    log.info("Resolved {} trajectory waypoints from Flight Plan '{}' GeoJSON planned_route",
                            extracted.size(), flight.id());
                    return extracted;
                }
            }

            if (flight.waypoints() != null && flight.waypoints().size() >= 2) {
                log.info("Resolved {} trajectory waypoints from Flight Plan '{}' waypoints list",
                        flight.waypoints().size(), flight.id());
                return flight.waypoints();
            }
        }

        throw new BadRequestException(MessageCode.INVALID_SIMULATION_WAYPOINTS, "reason",
                "Flight route has insufficient waypoints (min 2 required)");
    }

    private WaypointVm findMatchingStructuredWaypoint(double lat, double lon, List<WaypointVm> structured) {
        if (structured == null || structured.isEmpty()) {
            return null;
        }
        for (WaypointVm wp : structured) {
            if (wp != null && wp.lat() != null && wp.lon() != null
                    && calculateHaversineDistance(lat, lon, wp.lat(), wp.lon()) <= 15.0) {
                return wp;
            }
        }
        return null;
    }

    private double calculateTotalDistance(List<WaypointVm> waypoints) {
        double total = 0.0;
        for (int i = 0; i < waypoints.size() - 1; i++) {
            total += calculateHaversineDistance(
                    waypoints.get(i).lat(), waypoints.get(i).lon(),
                    waypoints.get(i + 1).lat(), waypoints.get(i + 1).lon());
        }
        return total;
    }

    private static double calculateHaversineDistance(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(rLat1) * Math.cos(rLat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_METERS * c;
    }

    private static double calculateBearing(double lat1, double lon1, double lat2, double lon2) {
        double phi1 = Math.toRadians(lat1);
        double phi2 = Math.toRadians(lat2);
        double deltaLambda = Math.toRadians(lon2 - lon1);

        double y = Math.sin(deltaLambda) * Math.cos(phi2);
        double x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda);
        double theta = Math.atan2(y, x);
        return (Math.toDegrees(theta) + 360.0) % 360.0;
    }

    private List<String> getScenarioParams(EmergencyScenarioType type) {
        return switch (type) {
            case GPS_FAILURE -> List.of("driftDistanceMeters", "lossDurationSeconds");
            case BATTERY_DRAIN -> List.of("dischargeRatePerSecond", "targetRemainingPercent");
            case C2_LOST -> List.of("reconnectionTimeoutSeconds", "failsafeAction");
            case MOTOR_FAILURE -> List.of("failedMotorIndex", "descentRateMps");
            case GEOFENCE_BREACH -> List.of("breachZoneId", "deviationMeters");
        };
    }

    private String extractCurrentBearerToken() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof JwtAuthenticationToken jwtAuth && jwtAuth.getToken() != null) {
            return jwtAuth.getToken().getTokenValue();
        }
        return null;
    }

    @PreDestroy
    public void cleanup() {
        telemetryBatchFlushEnabled = false;
        scheduler.shutdownNow();
        tickExecutor.shutdownNow();
        telemetryBatchQueue.clear();
        queuedTelemetryCount.set(0);
    }

    private record QueuedTelemetry(TelemetryPushVm payload, String bearerToken) {
    }

    private record CachedSegment(
            double horizM,
            double dzM,
            double len3dM,
            double bearingDeg,
            double targetSpeed3dMps,
            double horizSpeedMps,
            double vertSpeedMps,
            boolean isVerticalOnly) {
    }

    private record RuntimeSnapshot(
            String sessionId,
            String droneId,
            SimulationStatus status,
            double speed,
            double timeScale,
            double currentLat,
            double currentLon,
            double currentAlt,
            double currentHeading,
            double currentBattery,
            double lastReportedBattery,
            double progress,
            double cumulativeTraveled,
            int currentSegment,
            String activeScenario,
            boolean failsafeRerouteActive,
            boolean takeoffClimbActive,
            boolean forcedDescentActive,
            boolean holdingByCommand,
            boolean terminalDescentActive,
            double verticalSpeed) {
    }

    private record PendingEvent(
            String sessionId,
            String eventType,
            String scenario,
            String message,
            String severity,
            Map<String, Object> configJson) {
    }

    private record PendingAck(
            String commandId,
            String droneId,
            String flightId,
            String commandType,
            String status,
            String message) {
    }

    private static class SimulationSessionRuntime {
        final ReentrantLock lock = new ReentrantLock();
        final Object tickLifecycleMonitor = new Object();
        final AtomicBoolean tickInFlight = new AtomicBoolean(false);
        volatile boolean tickerSuspended = false;
        final String sessionId;
        final String droneId;
        final String flightId;
        final String bearerToken;
        String departureHubId;
        String arrivalHubId;
        final String originalArrivalHubId;
        final double defaultCruiseAlt;
        final String lostC2LinkProcedure;
        final double tickPeriodSec;
        final List<WaypointVm> originalWaypoints;
        final List<WaypointVm> waypoints;
        final WaypointVm originWaypoint;
        WaypointVm homePadWaypoint;
        WaypointVm arrivalPadWaypoint;
        final WaypointVm originalArrivalPadWaypoint;
        double totalDistance;
        CachedSegment[] cachedSegments = new CachedSegment[0];
        boolean hasGroundTakeoffFirstSeg = false;
        boolean hasTwoPhaseTakeoff = false;
        int takeoffClimbEndSegment = 1;
        double takeoffClimbTargetAlt;
        boolean hasTwoPhaseTerminalDescent = false;
        boolean hasTerminalVerticalFinalSeg = false;
        double cruiseSpeed;

        SimulationStatus status;
        double speed;
        double timeScale;
        int currentSegment = 0;
        double distanceInSegment = 0.0;
        double cumulativeTraveled = 0.0;
        double currentLat;
        double currentLon;
        double currentAlt;
        double currentHeading;
        double lastYawRateRadPerSec = 0.0;
        double lastVertSpeedMps = 0.0;
        double cachedCosLatDeg = Double.NaN;
        double cachedInvCosLat = 1.0;
        double currentBattery;
        double lastReportedBattery;
        String activeScenario;
        Map<String, Object> scenarioConfig;
        double scenarioRemainingSimSeconds = -1.0;
        double ouDriftN = 0.0;
        double ouDriftE = 0.0;
        String pendingScenario;
        Map<String, Object> pendingScenarioConfig;
        Map<String, Object> pendingTrigger;
        double elapsedSimSeconds = 0.0;
        double remainingHoverSeconds = 0.0;
        boolean holdingByCommand = false;
        boolean forcedDescentActive = false;
        boolean emergencyStopActive = false;
        boolean failsafeRerouteActive = false;
        boolean rtlActive = false;
        boolean divertLandingActive = false;
        boolean takeoffClimbActive = false;
        boolean operatorOverride = false;
        boolean ackPendingOnNextTick = false;
        final List<String> activeCommandIds = new ArrayList<>();
        String activeCommandType = null;
        double c2LostSeconds = 0.0;
        double forcedDescentRateMps = 3.5;
        String forcedDescentReason = null;
        Double targetAltitudeOverride = null;
        long tickCount = 0;
        volatile long lastExternalCheckMs = System.currentTimeMillis();
        volatile ScheduledFuture<?> scheduledFuture;

        SimulationSessionRuntime(
                SimulationSession session,
                List<WaypointVm> waypoints,
                String bearerToken,
                String departureHubId,
                String arrivalHubId,
                Double defaultCruiseAlt) {
            this(session, waypoints, bearerToken, departureHubId, arrivalHubId, defaultCruiseAlt, null, 1.0);
        }

        SimulationSessionRuntime(
                SimulationSession session,
                List<WaypointVm> waypoints,
                String bearerToken,
                String departureHubId,
                String arrivalHubId,
                Double defaultCruiseAlt,
                String lostC2LinkProcedure) {
            this(session, waypoints, bearerToken, departureHubId, arrivalHubId, defaultCruiseAlt, lostC2LinkProcedure, 1.0);
        }

        SimulationSessionRuntime(
                SimulationSession session,
                List<WaypointVm> waypoints,
                String bearerToken,
                String departureHubId,
                String arrivalHubId,
                Double defaultCruiseAlt,
                String lostC2LinkProcedure,
                double tickPeriodSec) {
            this.sessionId = session.getId();
            this.droneId = session.getDroneId();
            this.flightId = session.getFlightId();
            this.bearerToken = bearerToken;
            this.departureHubId = departureHubId;
            this.arrivalHubId = arrivalHubId;
            this.originalArrivalHubId = arrivalHubId;
            this.lostC2LinkProcedure = lostC2LinkProcedure;
            this.tickPeriodSec = tickPeriodSec > 0.0 ? tickPeriodSec : 1.0;
            this.originalWaypoints = List.copyOf(waypoints);
            this.waypoints = new ArrayList<>(waypoints);
            this.originWaypoint = waypoints.getFirst();
            WaypointVm lastWp = waypoints.getLast();
            this.homePadWaypoint = new WaypointVm(originWaypoint.lat(), originWaypoint.lon(), 0.0);
            this.arrivalPadWaypoint = new WaypointVm(lastWp.lat(), lastWp.lon(), 0.0);
            this.originalArrivalPadWaypoint = this.arrivalPadWaypoint;
            this.defaultCruiseAlt = defaultCruiseAlt != null && defaultCruiseAlt > 0.0
                    ? defaultCruiseAlt
                    : (originWaypoint.alt() > 0.0 ? originWaypoint.alt() : 50.0);
            this.takeoffClimbTargetAlt = this.defaultCruiseAlt;
            this.status = session.getStatus();
            this.cruiseSpeed = session.getSpeed() != null && session.getSpeed() > 0 ? session.getSpeed() : 15.0;
            this.speed = this.cruiseSpeed;
            this.timeScale = session.getTimeScale() != null ? session.getTimeScale() : 1.0;
            this.currentBattery = session.getCurrentBattery() != null ? session.getCurrentBattery() : 100.0;
            this.lastReportedBattery = this.currentBattery;
            this.activeScenario = session.getActiveScenario();

            rebuildSegments();

            WaypointVm first = waypoints.getFirst();
            this.currentLat = first.lat();
            this.currentLon = first.lon();
            this.currentAlt = first.alt();
            this.currentHeading = first.headingAtWaypoint() != null
                    ? first.headingAtWaypoint()
                    : (cachedSegments.length > 0 && !cachedSegments[0].isVerticalOnly()
                            ? cachedSegments[0].bearingDeg()
                            : 0.0);
            getInvCosLat();
        }

        double getInvCosLat() {
            if (Double.isNaN(cachedCosLatDeg) || Math.abs(currentLat - cachedCosLatDeg) > 0.05) {
                cachedCosLatDeg = currentLat;
                cachedInvCosLat = 1.0 / Math.max(1e-6, Math.cos(Math.toRadians(currentLat)));
            }
            return cachedInvCosLat;
        }

        boolean isCurrentSegmentTerminalDescent() {
            int n = waypoints.size();
            if (hasTerminalVerticalFinalSeg && currentSegment == n - 2) {
                return true;
            }
            return hasTwoPhaseTerminalDescent && currentSegment == n - 3;
        }

        RuntimeSnapshot snapshot() {
            boolean terminalDescent = !takeoffClimbActive && !rtlActive && !divertLandingActive
                    && isCurrentSegmentTerminalDescent();
            return new RuntimeSnapshot(
                    sessionId,
                    droneId,
                    status,
                    speed,
                    timeScale,
                    currentLat,
                    currentLon,
                    currentAlt,
                    currentHeading,
                    currentBattery,
                    lastReportedBattery,
                    calculateProgress(),
                    cumulativeTraveled,
                    currentSegment,
                    activeScenario,
                    failsafeRerouteActive,
                    takeoffClimbActive,
                    forcedDescentActive,
                    holdingByCommand,
                    terminalDescent,
                    lastVertSpeedMps);
        }

        void cancelFutures(boolean mayInterruptIfRunning) {
            ScheduledFuture<?> tickFuture = this.scheduledFuture;
            if (tickFuture != null) {
                tickFuture.cancel(mayInterruptIfRunning);
            }
        }

        void registerActiveCommand(String commandId, String cmdType) {
            if (!cmdType.equals(this.activeCommandType)) {
                this.activeCommandIds.clear();
                this.activeCommandType = cmdType;
            }
            if (commandId != null && !commandId.isBlank() && !this.activeCommandIds.contains(commandId)) {
                this.activeCommandIds.add(commandId);
            }
        }

        List<String> drainActiveCommandIdsExcept(String keepCommandId) {
            List<String> drained = new ArrayList<>();
            for (String id : activeCommandIds) {
                if (!id.equals(keepCommandId)) {
                    drained.add(id);
                }
            }
            activeCommandIds.clear();
            activeCommandType = null;
            return drained;
        }

        void drainActiveCommandsToAcks(List<PendingAck> out, String status, String message) {
            if (activeCommandIds.isEmpty()) {
                return;
            }
            String cmdType = this.activeCommandType;
            for (String cmdId : activeCommandIds) {
                out.add(new PendingAck(cmdId, droneId, flightId, cmdType, status, message));
            }
            activeCommandIds.clear();
            activeCommandType = null;
        }

        void rebuildSegments() {
            int segCount = Math.max(0, waypoints.size() - 1);
            CachedSegment[] segs = new CachedSegment[segCount];
            double total = 0.0;
            for (int i = 0; i < segCount; i++) {
                WaypointVm p1 = waypoints.get(i);
                WaypointVm p2 = waypoints.get(i + 1);
                double horiz = calculateHaversineDistance(p1.lat(), p1.lon(), p2.lat(), p2.lon());
                double dz = p2.alt() - p1.alt();
                double len3d = Math.hypot(horiz, Math.abs(dz));
                boolean verticalOnly = horiz <= 1.0;
                double bearing = horiz > 0.1 ? calculateBearing(p1.lat(), p1.lon(), p2.lat(), p2.lon()) : 0.0;

                double baseSpeed = (p2.speed() != null && p2.speed() > 0.0) ? p2.speed() : cruiseSpeed;
                double maxVertRate = dz >= 0.0 ? MAX_CONTROLLED_CLIMB_MPS : MAX_CONTROLLED_DESCENT_MPS;
                double targetSpeed3d;
                if (verticalOnly) {
                    targetSpeed3d = Math.min(baseSpeed, maxVertRate);
                } else if (Math.abs(dz) > 0.5 && len3d > 0.001) {
                    double projectedVertRate = baseSpeed * (Math.abs(dz) / len3d);
                    targetSpeed3d = projectedVertRate > maxVertRate
                            ? maxVertRate * (len3d / Math.abs(dz))
                            : baseSpeed;
                } else {
                    targetSpeed3d = baseSpeed;
                }
                double safeLen3d = Math.max(0.001, len3d);
                double horizSpeed = verticalOnly ? 0.0 : targetSpeed3d * (horiz / safeLen3d);
                double vertSpeed = targetSpeed3d * (dz / safeLen3d);

                segs[i] = new CachedSegment(horiz, dz, len3d, bearing, targetSpeed3d, horizSpeed, vertSpeed, verticalOnly);
                total += len3d;
            }
            this.cachedSegments = segs;
            this.totalDistance = Math.max(total, 0.001);

            int n = waypoints.size();
            this.hasGroundTakeoffFirstSeg = n >= 2 && waypoints.get(0).alt() <= 1.0 && segs[0].horizM() <= 1.0;
            this.hasTwoPhaseTakeoff = n >= 3
                    && segs[0].horizM() <= 2.0
                    && waypoints.get(1).alt() <= TAKEOFF_SAFE_CLEARANCE_M + 0.5
                    && waypoints.get(2).alt() > waypoints.get(1).alt() + 1.0;
            this.takeoffClimbEndSegment = hasTwoPhaseTakeoff ? 2 : 1;
            this.takeoffClimbTargetAlt = hasTwoPhaseTakeoff
                    ? waypoints.get(2).alt()
                    : ((n >= 2 && segs[0].horizM() <= 2.0) ? waypoints.get(1).alt() : defaultCruiseAlt);
            this.hasTerminalVerticalFinalSeg = n >= 2
                    && waypoints.getLast().alt() <= 2.0
                    && segs[n - 2].horizM() <= 2.0;
            this.hasTwoPhaseTerminalDescent = n >= 4
                    && waypoints.getLast().alt() <= 2.0
                    && waypoints.get(n - 2).alt() <= TAKEOFF_SAFE_CLEARANCE_M + 0.5
                    && segs[n - 2].horizM() <= 2.0;
        }

        void updateRemainingAirborneWaypointsAltitude(double clampedAlt) {
            double oldSegLen = (currentSegment < cachedSegments.length)
                    ? cachedSegments[currentSegment].len3dM()
                    : 0.0;
            double progressFraction = oldSegLen > 0.001
                    ? Math.min(1.0, distanceInSegment / oldSegLen)
                    : 0.0;
            int n = waypoints.size();
            boolean hasTwoPhaseArr = n >= 4
                    && waypoints.get(n - 1).alt() <= 1.0
                    && Math.abs(waypoints.get(n - 2).alt() - TAKEOFF_SAFE_CLEARANCE_M) <= 0.5
                    && waypoints.get(n - 3).alt() > TAKEOFF_SAFE_CLEARANCE_M + 0.5
                    && cachedSegments[n - 2].horizM() <= 2.0;
            for (int i = Math.max(0, currentSegment); i < n; i++) {
                WaypointVm wp = waypoints.get(i);
                if (wp != null && wp.alt() > 1.0) {
                    double nextAlt = (hasTwoPhaseArr && i == n - 2)
                            ? Math.min(TAKEOFF_SAFE_CLEARANCE_M, clampedAlt)
                            : clampedAlt;
                    waypoints.set(i, new WaypointVm(
                            wp.lat(), wp.lon(), nextAlt, wp.speed(), wp.hoverDurationSec(), wp.headingAtWaypoint()));
                }
            }
            rebuildSegments();
            if (currentSegment < cachedSegments.length) {
                distanceInSegment = progressFraction * cachedSegments[currentSegment].len3dM();
            }
        }

        void rerouteTo(WaypointVm destination) {
            reroutePath(List.of(new WaypointVm(currentLat, currentLon, currentAlt), destination));
        }

        void reroutePath(List<WaypointVm> path) {
            this.waypoints.clear();
            this.waypoints.addAll(path);
            rebuildSegments();
            this.currentSegment = 0;
            this.distanceInSegment = 0.0;
            this.cumulativeTraveled = 0.0;
            this.lastYawRateRadPerSec = 0.0;
            for (CachedSegment seg : cachedSegments) {
                if (seg.horizM() > 0.5) {
                    this.currentHeading = seg.bearingDeg();
                    break;
                }
            }
        }

        void rejoinOriginalRoute() {
            if (originalWaypoints == null || originalWaypoints.size() < 2) {
                return;
            }
            int bestSegIdx = -1;
            double bestCrossDist = Double.MAX_VALUE;
            double bestProjLat = currentLat;
            double bestProjLon = currentLon;
            double bestProjAlt = defaultCruiseAlt;

            double cosLat = Math.max(1e-6, Math.cos(Math.toRadians(currentLat)));
            double lonScale = 111320.0 * cosLat;
            for (int i = 0; i < originalWaypoints.size() - 1; i++) {
                WaypointVm a = originalWaypoints.get(i);
                WaypointVm b = originalWaypoints.get(i + 1);
                double ax = (a.lon() - currentLon) * lonScale;
                double ay = (a.lat() - currentLat) * 111320.0;
                double bx = (b.lon() - currentLon) * lonScale;
                double by = (b.lat() - currentLat) * 111320.0;
                double dx = bx - ax;
                double dy = by - ay;
                double lenSq = dx * dx + dy * dy;
                if (lenSq <= 4.0) {
                    continue;
                }
                double t = Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / lenSq));
                double px = ax + t * dx;
                double py = ay + t * dy;
                double crossDist = Math.hypot(px, py);

                double qLat = a.lat() + t * (b.lat() - a.lat());
                double qLon = a.lon() + t * (b.lon() - a.lon());
                double startAirAlt = a.alt() > 2.0 ? a.alt() : (b.alt() > 2.0 ? b.alt() : defaultCruiseAlt);
                double endAirAlt = b.alt() > 2.0 ? b.alt() : startAirAlt;
                double qAlt = startAirAlt + t * (endAirAlt - startAirAlt);

                if (crossDist + 1.0 < bestCrossDist
                        || (Math.abs(crossDist - bestCrossDist) <= 1.0 && i > bestSegIdx)) {
                    bestCrossDist = crossDist;
                    bestSegIdx = i;
                    bestProjLat = qLat;
                    bestProjLon = qLon;
                    bestProjAlt = qAlt;
                }
            }

            if (bestSegIdx < 0) {
                bestSegIdx = originalWaypoints.size() - 2;
                WaypointVm target = originalWaypoints.get(bestSegIdx + 1);
                bestProjLat = target.lat();
                bestProjLon = target.lon();
                bestProjAlt = target.alt() > 2.0 ? target.alt() : defaultCruiseAlt;
                bestCrossDist = calculateHaversineDistance(currentLat, currentLon, bestProjLat, bestProjLon);
            }

            WaypointVm segEnd = originalWaypoints.get(bestSegIdx + 1);
            double distProjToSegEnd = calculateHaversineDistance(
                    bestProjLat, bestProjLon, segEnd.lat(), segEnd.lon());

            List<WaypointVm> rejoined = new ArrayList<>();
            rejoined.add(new WaypointVm(currentLat, currentLon, currentAlt));
            if ((bestCrossDist > 3.0 || Math.abs(currentAlt - bestProjAlt) > 2.0) && distProjToSegEnd > 15.0) {
                double interceptSpeed = bestCrossDist <= 3.0
                        ? (bestProjAlt >= currentAlt ? MAX_CONTROLLED_CLIMB_MPS : MAX_CONTROLLED_DESCENT_MPS)
                        : cruiseSpeed;
                rejoined.add(new WaypointVm(bestProjLat, bestProjLon, bestProjAlt, interceptSpeed, 0, null));
            }
            for (int i = bestSegIdx + 1; i < originalWaypoints.size(); i++) {
                rejoined.add(originalWaypoints.get(i));
            }
            reroutePath(rejoined);
        }

        void restoreOriginalWaypointsAltitude() {
            if (originalWaypoints == null || originalWaypoints.isEmpty()) {
                return;
            }
            double oldSegLen = (currentSegment < cachedSegments.length)
                    ? cachedSegments[currentSegment].len3dM()
                    : 0.0;
            double progressFraction = oldSegLen > 0.001
                    ? Math.min(1.0, distanceInSegment / oldSegLen)
                    : 0.0;

            boolean indexAligned = waypoints.size() == originalWaypoints.size();
            Map<Long, List<WaypointVm>> spatialGrid = null;
            double lonScale = 111320.0 / getInvCosLat();

            for (int i = Math.max(0, currentSegment); i < waypoints.size(); i++) {
                WaypointVm wp = waypoints.get(i);
                if (wp != null && wp.alt() > 1.0) {
                    double targetOrigAlt;
                    if (indexAligned
                            && Math.abs(wp.lat() - originalWaypoints.get(i).lat()) < 1e-5
                            && Math.abs(wp.lon() - originalWaypoints.get(i).lon()) < 1e-5
                            && originalWaypoints.get(i).alt() > 2.0) {
                        targetOrigAlt = originalWaypoints.get(i).alt();
                    } else {
                        if (spatialGrid == null) {
                            spatialGrid = buildOriginalWaypointGrid();
                        }
                        targetOrigAlt = resolveOriginalAltitudeFromGrid(wp.lat(), wp.lon(), spatialGrid, lonScale);
                    }
                    if (Math.abs(wp.alt() - targetOrigAlt) > 0.5) {
                        waypoints.set(i, new WaypointVm(
                                wp.lat(), wp.lon(), targetOrigAlt, wp.speed(), wp.hoverDurationSec(), wp.headingAtWaypoint()));
                    }
                }
            }
            rebuildSegments();
            if (currentSegment < cachedSegments.length) {
                distanceInSegment = progressFraction * cachedSegments[currentSegment].len3dM();
            }
            double plannedAlt = resolveCurrentSegmentPlannedAltitude(progressFraction);
            if (Math.abs(currentAlt - plannedAlt) > 0.5) {
                this.targetAltitudeOverride = plannedAlt;
            }
        }

        private Map<Long, List<WaypointVm>> buildOriginalWaypointGrid() {
            Map<Long, List<WaypointVm>> grid = new java.util.HashMap<>(originalWaypoints.size() * 2);
            for (WaypointVm orig : originalWaypoints) {
                if (orig != null && orig.alt() > 2.0) {
                    long key = packGridCell(Math.round(orig.lat() * 1000.0), Math.round(orig.lon() * 1000.0));
                    grid.computeIfAbsent(key, k -> new ArrayList<>(2)).add(orig);
                }
            }
            return grid;
        }

        private static long packGridCell(long latCell, long lonCell) {
            return (latCell << 32) ^ (lonCell & 0xFFFFFFFFL);
        }

        private double resolveOriginalAltitudeFromGrid(
                double lat, double lon, Map<Long, List<WaypointVm>> grid, double lonScale) {
            long cLat = Math.round(lat * 1000.0);
            long cLon = Math.round(lon * 1000.0);
            double bestDistSq = Double.MAX_VALUE;
            double bestAlt = defaultCruiseAlt;
            for (long dLat = -1; dLat <= 1; dLat++) {
                for (long dLon = -1; dLon <= 1; dLon++) {
                    List<WaypointVm> bucket = grid.get(packGridCell(cLat + dLat, cLon + dLon));
                    if (bucket == null) {
                        continue;
                    }
                    for (WaypointVm orig : bucket) {
                        double dx = (orig.lon() - lon) * lonScale;
                        double dy = (orig.lat() - lat) * 111320.0;
                        double dSq = dx * dx + dy * dy;
                        if (dSq < bestDistSq) {
                            bestDistSq = dSq;
                            bestAlt = orig.alt();
                        }
                    }
                }
            }
            if (bestDistSq < Double.MAX_VALUE) {
                return bestAlt;
            }
            for (WaypointVm orig : originalWaypoints) {
                if (orig != null && orig.alt() > 2.0) {
                    double dx = (orig.lon() - lon) * lonScale;
                    double dy = (orig.lat() - lat) * 111320.0;
                    double dSq = dx * dx + dy * dy;
                    if (dSq < bestDistSq) {
                        bestDistSq = dSq;
                        bestAlt = orig.alt();
                    }
                }
            }
            return bestAlt;
        }

        private double resolveCurrentSegmentPlannedAltitude(double progressFraction) {
            if (currentSegment + 1 < waypoints.size()) {
                WaypointVm p1 = waypoints.get(currentSegment);
                WaypointVm p2 = waypoints.get(currentSegment + 1);
                if (p1.alt() > 2.0 && p2.alt() > 2.0) {
                    return p1.alt() + progressFraction * (p2.alt() - p1.alt());
                }
                if (p1.alt() > 2.0) {
                    return p1.alt();
                }
                if (p2.alt() > 2.0) {
                    return p2.alt();
                }
            }
            return defaultCruiseAlt;
        }

        String resolveNearbyHubId(double thresholdMeters) {
            if (arrivalHubId != null && !arrivalHubId.isBlank()
                    && calculateHaversineDistance(currentLat, currentLon,
                            arrivalPadWaypoint.lat(), arrivalPadWaypoint.lon()) <= thresholdMeters) {
                return arrivalHubId;
            }
            if (departureHubId != null && !departureHubId.isBlank()
                    && calculateHaversineDistance(currentLat, currentLon,
                            homePadWaypoint.lat(), homePadWaypoint.lon()) <= thresholdMeters) {
                return departureHubId;
            }
            return null;
        }

        double targetSpeedForCurrentSegment() {
            if (currentSegment < cachedSegments.length) {
                return cachedSegments[currentSegment].targetSpeed3dMps();
            }
            return cruiseSpeed;
        }

        void advance(double dtSec) {
            boolean preserveAltitude = forcedDescentActive
                    || targetAltitudeOverride != null
                    || "motor_failure".equalsIgnoreCase(activeScenario)
                    || currentBattery <= 5.0;

            if (dtSec <= 0.0) {
                lastYawRateRadPerSec = 0.0;
                return;
            }

            // Time-budget stepping ensures cruise-to-vertical-descent transitions never exceed each segment's speed cap.
            double remainingDt = dtSec;
            while (remainingDt > 1e-9 && currentSegment < cachedSegments.length) {
                CachedSegment seg = cachedSegments[currentSegment];
                double segSpeed = Math.max(0.1, seg.targetSpeed3dMps());
                double remDistInSeg = Math.max(0.0, seg.len3dM() - distanceInSegment);
                double timeToFinishSeg = remDistInSeg / segSpeed;

                if (remainingDt < timeToFinishSeg) {
                    double moveDist = segSpeed * remainingDt;
                    distanceInSegment += moveDist;
                    cumulativeTraveled += moveDist;
                    remainingDt = 0.0;
                } else {
                    cumulativeTraveled += remDistInSeg;
                    remainingDt -= timeToFinishSeg;
                    currentSegment++;
                    distanceInSegment = 0.0;
                    if (currentSegment < waypoints.size()) {
                        WaypointVm reached = waypoints.get(currentSegment);
                        if (reached.headingAtWaypoint() != null) {
                            currentHeading = reached.headingAtWaypoint();
                        }
                        if (reached.hoverDurationSec() != null && reached.hoverDurationSec() > 0) {
                            remainingHoverSeconds = reached.hoverDurationSec();
                            currentLat = reached.lat();
                            currentLon = reached.lon();
                            if (!preserveAltitude) {
                                currentAlt = reached.alt();
                            }
                            lastYawRateRadPerSec = 0.0;
                            return;
                        }
                    }
                }
            }

            if (currentSegment >= cachedSegments.length) {
                WaypointVm last = waypoints.getLast();
                currentLat = last.lat();
                currentLon = last.lon();
                if (!preserveAltitude) {
                    currentAlt = last.alt();
                }
                if (last.headingAtWaypoint() != null) {
                    currentHeading = last.headingAtWaypoint();
                }
                cumulativeTraveled = totalDistance;
                lastYawRateRadPerSec = 0.0;
            } else {
                WaypointVm p1 = waypoints.get(currentSegment);
                WaypointVm p2 = waypoints.get(currentSegment + 1);
                CachedSegment seg = cachedSegments[currentSegment];
                double segLen = Math.max(seg.len3dM(), 0.001);
                double fraction = Math.min(1.0, distanceInSegment / segLen);

                currentLat = p1.lat() + fraction * (p2.lat() - p1.lat());
                currentLon = p1.lon() + fraction * (p2.lon() - p1.lon());
                if (!preserveAltitude) {
                    currentAlt = p1.alt() + fraction * (p2.alt() - p1.alt());
                }
                if (seg.horizM() > 0.1) {
                    double targetHeading = seg.bearingDeg();
                    double deltaDeg = (((targetHeading - currentHeading) % 360.0) + 540.0) % 360.0 - 180.0;
                    double maxTurnDeg = MAX_YAW_RATE_DEG_PER_SEC * dtSec;
                    double appliedTurnDeg = Math.max(-maxTurnDeg, Math.min(maxTurnDeg, deltaDeg));
                    currentHeading = (currentHeading + appliedTurnDeg + 360.0) % 360.0;
                    lastYawRateRadPerSec = Math.toRadians(appliedTurnDeg) / dtSec;
                } else {
                    lastYawRateRadPerSec = 0.0;
                }
            }
        }

        boolean isFinished() {
            return currentSegment >= cachedSegments.length;
        }

        double calculateProgress() {
            return Math.min(100.0, Math.round((cumulativeTraveled / totalDistance) * 1000.0) / 10.0);
        }
    }
}
