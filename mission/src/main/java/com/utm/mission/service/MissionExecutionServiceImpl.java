package com.utm.mission.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.mission.mapper.MissionExecutionMapper;
import com.utm.mission.model.Mission;
import com.utm.mission.model.MissionExecution;
import com.utm.mission.model.MissionExecutionLeg;
import com.utm.mission.model.Waypoint;
import com.utm.mission.model.enumeration.ExecutionMode;
import com.utm.mission.model.enumeration.ExecutionStatus;
import com.utm.mission.model.enumeration.FlightType;
import com.utm.mission.model.enumeration.LegStatus;
import com.utm.mission.model.enumeration.LostC2LinkProcedure;
import com.utm.mission.model.enumeration.MissionScheduleType;
import com.utm.mission.model.enumeration.MissionStatus;
import com.utm.mission.model.enumeration.OperationCategory;
import com.utm.mission.model.enumeration.StopoverType;
import com.utm.mission.model.enumeration.VisualLineOfSightMode;
import com.utm.mission.model.enumeration.WaypointType;
import com.utm.mission.repository.MissionExecutionLegRepository;
import com.utm.mission.repository.MissionExecutionRepository;
import com.utm.mission.repository.MissionRepository;
import com.utm.mission.repository.WaypointRepository;
import com.utm.mission.service.client.AirspaceClientService;
import com.utm.mission.service.client.DroneClientService;
import com.utm.mission.service.client.FlightClientService;
import com.utm.mission.service.client.HubClientService;
import com.utm.mission.service.fleet.FleetScoringService;
import com.utm.mission.util.MissionLegUtils;
import com.utm.mission.util.MissionRouteSplitter;
import com.utm.mission.viewmodel.client.DroneBriefVm;
import com.utm.mission.viewmodel.client.FlightBriefVm;
import com.utm.mission.viewmodel.client.FlightCreateRequestVm;
import com.utm.mission.viewmodel.client.FlightWaypointPayloadVm;
import com.utm.mission.viewmodel.client.HubBriefVm;
import com.utm.mission.viewmodel.execution.LegDroneAssignmentVm;
import com.utm.mission.viewmodel.execution.MissionExecutePostVm;
import com.utm.mission.viewmodel.execution.MissionExecutionAbortPostVm;
import com.utm.mission.viewmodel.execution.MissionExecutionLegVm;
import com.utm.mission.viewmodel.execution.MissionExecutionPlanVm;
import com.utm.mission.viewmodel.execution.MissionExecutionReassignLegPostVm;
import com.utm.mission.viewmodel.execution.MissionExecutionResultVm;
import com.utm.mission.viewmodel.execution.MissionExecutionVm;
import com.utm.mission.viewmodel.execution.PlannedLegVm;
import com.utm.mission.viewmodel.fleet.ScoredDroneCandidateVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.PriorityQueue;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

@Service
@Slf4j
public class MissionExecutionServiceImpl implements MissionExecutionService {

    private static final double DEFAULT_USABLE_WH = MissionLegUtils.DEFAULT_BATTERY_CAPACITY_WH
            * (1.0 - MissionLegUtils.RESERVE_FRACTION);
    private static final int MAX_CONCURRENT_PLAN_TASKS = 8;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final MissionExecutionRepository missionExecutionRepository;
    private final MissionExecutionMapper missionExecutionMapper;
    private final DroneClientService droneClientService;
    private final FlightClientService flightClientService;
    private final FleetScoringService fleetScoringService;
    private final MissionExecutionLegRepository missionExecutionLegRepository;
    private final HubClientService hubClientService;
    private final AirspaceClientService airspaceClientService;
    private final TransactionTemplate transactionTemplate;

    @Autowired
    public MissionExecutionServiceImpl(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            MissionExecutionRepository missionExecutionRepository,
            MissionExecutionMapper missionExecutionMapper,
            DroneClientService droneClientService,
            FlightClientService flightClientService,
            FleetScoringService fleetScoringService,
            @Autowired(required = false) MissionExecutionLegRepository missionExecutionLegRepository,
            @Autowired(required = false) HubClientService hubClientService,
            @Autowired(required = false) AirspaceClientService airspaceClientService,
            @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.missionExecutionRepository = missionExecutionRepository;
        this.missionExecutionMapper = missionExecutionMapper;
        this.droneClientService = droneClientService;
        this.flightClientService = flightClientService;
        this.fleetScoringService = fleetScoringService;
        this.missionExecutionLegRepository = missionExecutionLegRepository;
        this.hubClientService = hubClientService;
        this.airspaceClientService = airspaceClientService;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public MissionExecutionPlanVm getExecutionPlan(String missionId) {
        return getExecutionPlan(missionId, false);
    }

    @Override
    public MissionExecutionPlanVm getExecutionPlan(String missionId, boolean autoSplitByRange) {
        Mission mission = missionRepository.findById(missionId)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));

        List<Waypoint> waypoints = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
        if (waypoints.size() < 2 || isEmptySameHubLoop(mission, waypoints)) {
            throw new BadRequestException(MessageCode.MISSION_WAYPOINTS_LESS_THAN_TWO,
                    "Mission must have at least 2 distinct route waypoints to plan execution");
        }

        LoadedHubs loadedHubs = loadMissionHubsAndActive(mission, waypoints);
        Map<String, HubBriefVm> hubMap = loadedHubs.hubMap();
        List<HubBriefVm> activeHubs = loadedHubs.activeHubs();
        if (autoSplitByRange && !activeHubs.isEmpty()) {
            DroneBriefVm refDrone = resolveReferenceDroneForPlanSplit(mission);
            MissionRouteSplitter.RoutePlanResult splitResult = MissionRouteSplitter.planWaypointsWithHubs(
                    mission, waypoints, hubMap, activeHubs, refDrone, StopoverType.RECHARGE, 1.0);
            waypoints = splitResult.plannedWaypoints();
            hubMap = splitResult.enrichedHubMap();
        }
        List<MissionLegUtils.PlannedLegSpec> legSpecs = MissionLegUtils.decomposeIntoLegs(mission, waypoints, hubMap);

        List<PlannedLegVm> plannedLegs = new ArrayList<>();
        List<String> globalWarnings = new ArrayList<>();
        List<LocalizedMessageVm> warningMessages = new ArrayList<>();
        double totalDistance = 0.0;
        long totalDurationSec = 0L;
        double totalEnergyWh = 0.0;
        boolean allFeasible = true;
        boolean hasRelayHandoff = false;

        List<MissionLegUtils.BatteryCycleSegment> batterySegments =
                MissionLegUtils.calculateCumulativeBatterySegments(legSpecs, null, 1.0);
        for (MissionLegUtils.BatteryCycleSegment seg : batterySegments) {
            if (seg.legIndices().size() > 1 && seg.cumulativeEnergyWh() > DEFAULT_USABLE_WH) {
                int startLeg = seg.startLegIndex() + 1;
                int endLeg = seg.endLegIndex() + 1;
                String msg = String.format(Locale.US,
                        "Consecutive non-charging legs %d-%d require %.1f Wh cumulative (> %.1f Wh default usable); add a RECHARGE/BATTERY_SWAP hub stopover or call /waypoints/auto-plan-hubs",
                        startLeg, endLeg, seg.cumulativeEnergyWh(), DEFAULT_USABLE_WH);
                globalWarnings.add(msg);
                warningMessages.add(new LocalizedMessageVm(
                        "MISSION_WARN_CUMULATIVE_ENERGY",
                        Map.of(
                                "startLeg", startLeg,
                                "endLeg", endLeg,
                                "cumulativeWh", String.format(Locale.US, "%.1f", seg.cumulativeEnergyWh()),
                                "usableWh", String.format(Locale.US, "%.1f", DEFAULT_USABLE_WH)),
                        msg));
            }
        }

        final Map<String, HubBriefVm> finalHubMap = hubMap;
        final List<String> reqCaps = mission.getRequiredCapabilities();
        final boolean hasReqCaps = reqCaps != null && !reqCaps.isEmpty();
        Semaphore limiter = new Semaphore(MAX_CONCURRENT_PLAN_TASKS);
        record LegEvalFutures(CompletableFuture<List<String>> airspaceFuture, CompletableFuture<List<ScoredDroneCandidateVm>> candidatesFuture) {}
        List<LegEvalFutures> evalFutures = new ArrayList<>(legSpecs.size());
        for (MissionLegUtils.PlannedLegSpec leg : legSpecs) {
            HubBriefVm depHub = finalHubMap.get(leg.departureHubId());
            HubBriefVm arrHub = finalHubMap.get(leg.arrivalHubId());
            List<double[]> anchoredPath = MissionLegUtils.buildAnchoredCoordinates(leg.waypoints(), depHub, arrHub);
            CompletableFuture<List<String>> airspaceFuture = airspaceClientService != null
                    ? supplyAsyncLimited(limiter, () -> airspaceClientService.checkPathSafety(anchoredPath))
                    : CompletableFuture.completedFuture(List.of());
            CompletableFuture<List<ScoredDroneCandidateVm>> candidatesFuture = supplyAsyncLimited(limiter, () -> hasReqCaps
                    ? fleetScoringService.scoreCandidateDronesForLeg(leg, reqCaps)
                    : fleetScoringService.scoreCandidateDronesForLeg(leg));
            evalFutures.add(new LegEvalFutures(airspaceFuture, candidatesFuture));
        }
        for (int i = 0; i < legSpecs.size(); i++) {
            MissionLegUtils.PlannedLegSpec leg = legSpecs.get(i);
            if (leg.stopoverType() == StopoverType.RELAY_HANDOFF) { hasRelayHandoff = true; }
            HubBriefVm depHub = finalHubMap.get(leg.departureHubId());
            HubBriefVm arrHub = finalHubMap.get(leg.arrivalHubId());
            List<String> airspaceWarnings = joinUnchecked(evalFutures.get(i).airspaceFuture());
            if (airspaceWarnings == null) { airspaceWarnings = List.of(); }
            boolean airspaceSafe = airspaceWarnings.isEmpty();
            if (!airspaceSafe) {
                allFeasible = false;
                int legNum = leg.legIndex() + 1;
                String msg = "Leg " + legNum + " has restricted airspace violations";
                globalWarnings.add(msg);
                warningMessages.add(new LocalizedMessageVm("MISSION_WARN_LEG_AIRSPACE", Map.of("leg", legNum), msg));
            }
            List<ScoredDroneCandidateVm> candidates = joinUnchecked(evalFutures.get(i).candidatesFuture());
            if (candidates == null) { candidates = List.of(); }
            boolean hasEligibleDrone = candidates.stream().anyMatch(ScoredDroneCandidateVm::eligible);
            List<HubBriefVm> recommendedChargingHubs = List.of();
            if (!hasEligibleDrone && leg.estimatedEnergyWh() > DEFAULT_USABLE_WH) {
                if (depHub != null && arrHub != null && depHub.latitude() != null && arrHub.latitude() != null) {
                    recommendedChargingHubs = MissionRouteSplitter.findHubChainDijkstra(depHub.id(), depHub.latitude(), depHub.longitude(), arrHub.id(), arrHub.latitude(), arrHub.longitude(), 0.0, leg.payloadWeightKg(), DEFAULT_USABLE_WH, null, 1.0, activeHubs);
                }
                int legNum = leg.legIndex() + 1;
                String msg = "Leg " + legNum + " exceeds single-charge battery range; call POST /waypoints/auto-plan-hubs or enable autoSplitByRange";
                globalWarnings.add(msg);
                warningMessages.add(new LocalizedMessageVm("MISSION_WARN_LEG_RANGE", Map.of("leg", legNum), msg));
            }
            if (!hasEligibleDrone) { allFeasible = false; }
            long legDurationSec = MissionLegUtils.computeLegDurationSeconds(leg, null, finalHubMap);
            totalDistance += leg.distanceMeters();
            totalDurationSec += legDurationSec + (leg.groundTimeMinutes() * 60L);
            totalEnergyWh += leg.estimatedEnergyWh();
            plannedLegs.add(new PlannedLegVm(leg.legIndex(), leg.departureHubId(), depHub != null ? depHub.name() : null, leg.arrivalHubId(), arrHub != null ? arrHub.name() : null, leg.stopoverType(), leg.groundTimeMinutes(), leg.distanceMeters(), legDurationSec, leg.payloadWeightKg(), leg.estimatedEnergyWh(), airspaceSafe, airspaceWarnings, candidates, recommendedChargingHubs));
        }

        ExecutionMode recommendedMode = hasRelayHandoff
                ? ExecutionMode.MULTI_DRONE_RELAY
                : ExecutionMode.SAME_DRONE_SEQUENTIAL;

        return new MissionExecutionPlanVm(
                mission.getId(),
                mission.getName(),
                recommendedMode,
                plannedLegs.size(),
                Math.round(totalDistance * 100.0) / 100.0,
                totalDurationSec,
                Math.round(totalEnergyWh * 10.0) / 10.0,
                allFeasible,
                globalWarnings,
                plannedLegs,
                warningMessages);
    }

    @Override
    public MissionExecutionResultVm executeMission(String missionId, MissionExecutePostVm postVm) {
        return executeMissionInternal(missionId, postVm, "MANUAL");
    }

    public MissionExecutionResultVm executeScheduledMission(String missionId, String pilotId) {
        return executeScheduledMission(missionId, null, pilotId);
    }

    @Override
    public MissionExecutionResultVm executeScheduledMission(String missionId, String droneId, String pilotId) {
        boolean hasPreAssignedDrone = droneId != null && !droneId.isBlank();
        MissionExecutePostVm postVm = new MissionExecutePostVm(
                hasPreAssignedDrone ? droneId.trim() : null,
                pilotId,
                !hasPreAssignedDrone,
                ExecutionMode.SAME_DRONE_SEQUENTIAL,
                null,
                false);
        return executeMissionInternal(missionId, postVm, "SCHEDULED");
    }

    private MissionExecutionResultVm executeMissionInternal(
            String missionId,
            MissionExecutePostVm postVm,
            String triggerType) {
        record LoadedMission(Mission mission, List<Waypoint> waypoints, MissionStatus previousStatus) {
        }

        LoadedMission loaded = runInTransaction(() -> {
            Mission m = missionRepository.findById(missionId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));

            if (m.getStatus() == MissionStatus.EXECUTING || m.getStatus() == MissionStatus.PAUSED) {
                throw new BadRequestException(MessageCode.CANNOT_EDIT_EXECUTING_MISSION,
                        "Mission is already executing or paused");
            }

            List<Waypoint> wps = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
            if (wps.size() < 2 || isEmptySameHubLoop(m, wps)) {
                throw new BadRequestException(MessageCode.MISSION_WAYPOINTS_LESS_THAN_TWO,
                        "Mission must have at least 2 distinct route waypoints to execute");
            }
            return new LoadedMission(m, wps, m.getStatus());
        });

        Mission mission = loaded.mission();
        MissionStatus previousStatus = loaded.previousStatus();
        List<Waypoint> waypoints = loaded.waypoints();

        Map<String, HubBriefVm> hubMap;
        DroneBriefVm preloadedRefDrone = null;
        if (Boolean.TRUE.equals(postVm.autoSplitByRange()) && hubClientService != null) {
            LoadedHubs loadedHubs = loadMissionHubsAndActive(mission, waypoints);
            hubMap = loadedHubs.hubMap();
            List<HubBriefVm> activeHubs = loadedHubs.activeHubs();
            preloadedRefDrone = resolveReferenceDroneForSplit(mission, postVm);
            if (!activeHubs.isEmpty()) {
                StopoverType splitStopover = postVm.executionMode() == ExecutionMode.MULTI_DRONE_RELAY
                        ? StopoverType.RELAY_HANDOFF
                        : StopoverType.RECHARGE;
                MissionRouteSplitter.RoutePlanResult splitResult = MissionRouteSplitter.planWaypointsWithHubs(
                        mission, waypoints, hubMap, activeHubs, preloadedRefDrone, splitStopover, 1.0);
                waypoints = splitResult.plannedWaypoints();
                hubMap = splitResult.enrichedHubMap();
            }
        } else {
            hubMap = fetchRelevantHubs(mission, waypoints);
        }

        List<MissionLegUtils.PlannedLegSpec> legs = MissionLegUtils.decomposeIntoLegs(mission, waypoints, hubMap);
        ExecutionMode mode = resolveExecutionMode(postVm, legs);

        ZonedDateTime initialDepartureTime = mission.getScheduledAt() != null
                && mission.getScheduledAt().isAfter(ZonedDateTime.now())
                        ? mission.getScheduledAt()
                        : ZonedDateTime.now();

        ResolvedAssignments resolvedAssignments = resolveLegDroneAssignments(
                mission, postVm, mode, legs, hubMap, initialDepartureTime, preloadedRefDrone);
        Map<Integer, String> legDroneIds = resolvedAssignments.legDroneIds();
        Map<Integer, DroneBriefVm> legDrones = resolvedAssignments.legDrones();
        String primaryDroneId = legDroneIds.getOrDefault(0, postVm.droneId());
        List<MissionLegUtils.PlannedLegSpec> finalLegs = legs;

        MissionExecution savedExecution = runInTransaction(() -> {
            mission.setStatus(MissionStatus.EXECUTING);
            missionRepository.saveAndFlush(mission);

            MissionExecution execution = missionExecutionMapper.toEntity(postVm, missionId);
            execution.setPilotId(postVm.pilotId() != null && !postVm.pilotId().isBlank() ? postVm.pilotId().trim() : null);
            execution.setExecutionMode(mode);
            execution.setPrimaryDroneId(primaryDroneId);
            execution.setCurrentLegIndex(0);
            execution.setTotalLegs(finalLegs.size());
            execution.setCompletedLegs(0);
            execution.setCurrentWaypointIndex(0);
            execution.setCompletedWaypoints(0);
            if (execution.getWaypointLogs() == null) {
                execution.setWaypointLogs(new ArrayList<>());
            }
            execution.setTriggerType(triggerType);
            return missionExecutionRepository.saveAndFlush(execution);
        });

        record CreatedLegFlight(MissionLegUtils.PlannedLegSpec leg, FlightBriefVm flight, String droneId) {
        }

        List<FlightBriefVm> createdFlights = new ArrayList<>();
        List<CreatedLegFlight> createdLegFlights = new ArrayList<>();
        String previousFlightId = null;
        int requiredTurnaroundBeforeLeg = 0;

        DroneBriefVm primaryDrone = legDrones.get(0);
        Map<Integer, Double> sequentialExpectedBatteryPcts = mode == ExecutionMode.SAME_DRONE_SEQUENTIAL
                ? MissionLegUtils.computeExpectedInitialBatteryPcts(finalLegs, primaryDrone, 1.0)
                : Map.of();
        Map<String, Double> relayDroneSocPct = new HashMap<>();

        ZonedDateTime currentDepartureTime = initialDepartureTime;

        try {
            for (MissionLegUtils.PlannedLegSpec leg : finalLegs) {
                String assignedDroneId = legDroneIds.get(leg.legIndex());
                DroneBriefVm assignedDrone = legDrones.get(leg.legIndex());
                long flightDurationSeconds = MissionLegUtils.computeLegDurationSeconds(leg, assignedDrone, hubMap);
                ZonedDateTime scheduledArrival = currentDepartureTime.plusSeconds(flightDurationSeconds);

                Double cruisingAlt = extractCruisingAltitude(leg.waypoints());
                List<FlightWaypointPayloadVm> flightWaypoints = leg.waypoints().stream()
                        .map(this::toFlightWaypointPayload)
                        .toList();

                Double expectedInitialBatteryPct;
                if (mode == ExecutionMode.SAME_DRONE_SEQUENTIAL) {
                    expectedInitialBatteryPct = sequentialExpectedBatteryPcts.get(leg.legIndex());
                } else {
                    double startSoc = relayDroneSocPct.containsKey(assignedDroneId)
                            ? relayDroneSocPct.get(assignedDroneId)
                            : (assignedDrone != null && assignedDrone.currentBatteryPct() != null
                                    ? Math.max(0.0, Math.min(100.0, assignedDrone.currentBatteryPct()))
                                    : 100.0);
                    expectedInitialBatteryPct = Math.round(startSoc * 10.0) / 10.0;
                    if (leg.stopoverType() != null && leg.stopoverType().resetsBattery()) {
                        relayDroneSocPct.put(assignedDroneId, 100.0);
                    } else {
                        double effectiveCapWh = Math.max(1.0, MissionLegUtils.effectiveBatteryCapacityWh(assignedDrone));
                        double legWh = MissionLegUtils.estimateEnergyWh(
                                leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), assignedDrone, 1.0);
                        relayDroneSocPct.put(assignedDroneId, Math.max(0.0, startSoc - (legWh / effectiveCapWh) * 100.0));
                    }
                }

                String flightNumber = BusinessCodeGenerator.generate(CodePatternRule.FLIGHT_NUMBER);
                String notes = String.format("Generated from mission: %s (Leg %d/%d, mode=%s)",
                        mission.getName(), leg.legIndex() + 1, finalLegs.size(), mode.getValue());

                String resolvedPilotId = postVm.pilotId() != null && !postVm.pilotId().isBlank()
                        ? postVm.pilotId().trim()
                        : "SYSTEM";
                FlightCreateRequestVm flightReq = createMissionProfileFlightRequest(
                        mission,
                        flightNumber,
                        assignedDroneId,
                        leg.departureHubId(),
                        leg.arrivalHubId(),
                        resolvedPilotId,
                        currentDepartureTime,
                        scheduledArrival,
                        cruisingAlt,
                        notes,
                        savedExecution.getId(),
                        flightWaypoints,
                        missionId,
                        leg.legIndex(),
                        finalLegs.size(),
                        previousFlightId,
                        leg.payloadWeightKg(),
                        expectedInitialBatteryPct,
                        requiredTurnaroundBeforeLeg,
                        leg.stopoverType() != null ? leg.stopoverType().getValue() : StopoverType.NONE.getValue());

                FlightBriefVm flightVm = flightClientService.createFlight(flightReq)
                        .orElseThrow(() -> new BadRequestException(MessageCode.FLIGHT_CREATION_FAILED,
                                "flightNumber", flightNumber));

                createdFlights.add(flightVm);
                createdLegFlights.add(new CreatedLegFlight(leg, flightVm, assignedDroneId));

                previousFlightId = flightVm.id();
                int turnaroundMinutes = leg.stopoverType() == StopoverType.NONE
                        ? 0
                        : Math.max(0, leg.groundTimeMinutes());
                requiredTurnaroundBeforeLeg = turnaroundMinutes;
                currentDepartureTime = scheduledArrival.plusMinutes(turnaroundMinutes);
                log.info("Created flight {} for mission {} (Leg {}/{}, drone={}, turnaround={}m)",
                        flightNumber, missionId, leg.legIndex() + 1, finalLegs.size(), assignedDroneId, turnaroundMinutes);
            }
        } catch (RuntimeException ex) {
            if (!createdFlights.isEmpty()) {
                log.warn(
                        "Saga rollback triggered for mission {} execution {}: aborting {} previously created leg flight(s)",
                        missionId, savedExecution.getId(), createdFlights.size());
                for (FlightBriefVm created : createdFlights) {
                    if (created.id() != null) {
                        flightClientService.abortFlight(created.id(),
                                "Saga compensation: downstream leg creation failed");
                    }
                }
            }
            runInTransaction(() -> {
                missionExecutionRepository.delete(savedExecution);
                mission.setStatus(previousStatus);
                missionRepository.saveAndFlush(mission);
                return null;
            });
            throw ex;
        }

        List<MissionExecutionLeg> persistedLegs = runInTransaction(() -> {
            if (missionExecutionLegRepository == null) { return List.of(); }
            List<MissionExecutionLeg> toPersist = new ArrayList<>(createdLegFlights.size());
            for (CreatedLegFlight item : createdLegFlights) {
                MissionLegUtils.PlannedLegSpec leg = item.leg();
                MissionExecutionLeg legEntity = missionExecutionMapper.toLegEntity(
                        savedExecution.getId(), leg.legIndex(), item.flight().id(), item.droneId(),
                        leg.departureHubId(), leg.arrivalHubId(), leg.stopoverType(),
                        leg.groundTimeMinutes(), leg.estimatedEnergyWh());
                if (legEntity != null) { toPersist.add(legEntity); }
            }
            if (toPersist.isEmpty()) { return List.of(); }
            List<MissionExecutionLeg> flushed = missionExecutionLegRepository.saveAllAndFlush(toPersist);
            return (flushed != null && !flushed.isEmpty()) ? flushed : toPersist;
        });

        log.info("Mission ID: {} executed successfully with {} flight leg(s) in {} mode. Execution ID: {}",
                missionId, createdFlights.size(), mode, savedExecution.getId());

        MissionExecutionVm executionVm = toExecutionVm(savedExecution, persistedLegs);
        FlightBriefVm primaryFlight = createdFlights.isEmpty() ? null : createdFlights.getFirst();
        return new MissionExecutionResultVm(executionVm, primaryFlight, createdFlights);
    }

    private FlightWaypointPayloadVm toFlightWaypointPayload(Waypoint wp) {
        Map<String, Object> actions = wp.getActions() != null ? new HashMap<>(wp.getActions()) : null;
        if (wp.getHoverDurationSec() != null && wp.getHoverDurationSec() > 0) {
            if (actions == null) {
                actions = new HashMap<>();
            }
            if (!actions.containsKey("durationS") && !actions.containsKey("hoverDurationSec")) {
                actions.put("durationS", wp.getHoverDurationSec());
            }
        }
        WaypointType wpType = wp.getWaypointType() != null
                ? wp.getWaypointType()
                : (wp.getHubId() != null && !wp.getHubId().isBlank() ? WaypointType.HUB : WaypointType.COORDINATE);
        return new FlightWaypointPayloadVm(
                wp.getSequence(),
                wp.getName(),
                wp.getLatitude(),
                wp.getLongitude(),
                wp.getAltitude() != null ? wp.getAltitude() : (wpType == WaypointType.HUB ? 0.0 : 50.0),
                actions,
                wp.getConditions(),
                wpType.getValue(),
                wp.getHubId(),
                wp.getStopoverType() != null ? wp.getStopoverType().getValue() : StopoverType.NONE.getValue(),
                wp.getSpeedToWaypoint(),
                wp.getHeadingAtWaypoint(),
                wp.getTurnRadius(),
                wp.getHoverDurationSec() != null ? wp.getHoverDurationSec() : 0,
                Boolean.TRUE.equals(wp.getWaitForConfirmation()),
                wp.getPayloadDeltaKg() != null ? wp.getPayloadDeltaKg() : 0.0);
    }

    private Double extractCruisingAltitude(List<Waypoint> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return MissionLegUtils.DEFAULT_CRUISING_ALTITUDE_AGL;
        }
        return waypoints.stream()
                .map(Waypoint::getAltitude)
                .filter(Objects::nonNull)
                .filter(alt -> alt > 0.0)
                .mapToDouble(Double::doubleValue)
                .max()
                .orElse(MissionLegUtils.DEFAULT_CRUISING_ALTITUDE_AGL);
    }

    private <T> T runInTransaction(Supplier<T> action) {
        if (transactionTemplate == null) {
            return action.get();
        }
        return transactionTemplate.execute(status -> action.get());
    }

    @Override
    @Transactional(readOnly = true)
    public MissionExecutionVm getExecutionById(String id) {
        MissionExecution execution = missionExecutionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", id));
        List<MissionExecutionLeg> legs = missionExecutionLegRepository != null
                ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(id)
                : List.of();
        return toExecutionVm(execution, legs);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MissionExecutionVm> getExecutionsByMissionId(String missionId) {
        List<MissionExecution> executions = missionExecutionRepository.findByMissionIdOrderByStartedAtDesc(missionId);
        if (executions == null || executions.isEmpty()) {
            return List.of();
        }
        if (missionExecutionLegRepository == null) {
            return missionExecutionMapper.toVmList(executions);
        }
        List<String> executionIds = executions.stream()
                .map(MissionExecution::getId)
                .filter(Objects::nonNull)
                .toList();
        Map<String, List<MissionExecutionLeg>> legsByExec = new HashMap<>();
        if (!executionIds.isEmpty()) {
            List<MissionExecutionLeg> allLegs = missionExecutionLegRepository
                    .findByExecutionIdInOrderByExecutionIdAscLegIndexAsc(executionIds);
            if (allLegs != null) {
                for (MissionExecutionLeg leg : allLegs) {
                    if (leg != null && leg.getExecutionId() != null) {
                        legsByExec.computeIfAbsent(leg.getExecutionId(), k -> new ArrayList<>()).add(leg);
                    }
                }
            }
        }
        return executions.stream()
                .map(exec -> toExecutionVm(exec, legsByExec.getOrDefault(exec.getId(), List.of())))
                .toList();
    }

    @Override
    public MissionExecutionVm pauseExecution(String executionId) {
        record DroneCmd(String droneId, String flightId) {}
        record PausePlan(MissionExecutionVm vm, List<DroneCmd> commands) {}
        PausePlan plan = runInTransaction(() -> {
            MissionExecution execution = lockExecution(executionId).orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId));
            if (execution.getStatus() != ExecutionStatus.IN_PROGRESS) { throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE, "Only IN_PROGRESS executions can be paused"); }
            List<MissionExecutionLeg> legs = missionExecutionLegRepository != null ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId) : List.of();
            List<DroneCmd> cmds = new ArrayList<>();
            for (MissionExecutionLeg leg : legs) {
                if (leg.getStatus() == LegStatus.ACTIVE && leg.getDroneId() != null) { cmds.add(new DroneCmd(leg.getDroneId(), leg.getFlightId())); }
            }
            execution.setStatus(ExecutionStatus.PAUSED);
            execution.setPausedAt(ZonedDateTime.now());
            missionExecutionRepository.saveAndFlush(execution);
            missionRepository.findById(execution.getMissionId()).ifPresent(mission -> { mission.setStatus(MissionStatus.PAUSED); missionRepository.saveAndFlush(mission); });
            log.info("Paused mission execution {} (mission {})", executionId, execution.getMissionId());
            return new PausePlan(toExecutionVm(execution, legs), cmds);
        });
        for (DroneCmd cmd : plan.commands()) {
            droneClientService.sendDroneCommand(cmd.droneId(), "HOVER", cmd.flightId(), "{\"reason\":\"Mission execution paused by operator\"}");
        }
        return plan.vm();
    }

    @Override
    public MissionExecutionVm resumeExecution(String executionId) {
        record DroneCmd(String droneId, String flightId) {}
        record ResumePlan(MissionExecutionVm vm, List<DroneCmd> commands) {}
        ResumePlan plan = runInTransaction(() -> {
            MissionExecution execution = lockExecution(executionId).orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId));
            if (execution.getStatus() != ExecutionStatus.PAUSED) { throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE, "Only PAUSED executions can be resumed"); }
            List<MissionExecutionLeg> legs = missionExecutionLegRepository != null ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId) : List.of();
            List<DroneCmd> cmds = new ArrayList<>();
            for (MissionExecutionLeg leg : legs) {
                if (leg.getStatus() == LegStatus.ACTIVE && leg.getDroneId() != null) { cmds.add(new DroneCmd(leg.getDroneId(), leg.getFlightId())); }
            }
            execution.setStatus(ExecutionStatus.IN_PROGRESS);
            execution.setPausedAt(null);
            missionExecutionRepository.saveAndFlush(execution);
            missionRepository.findById(execution.getMissionId()).ifPresent(mission -> { mission.setStatus(MissionStatus.EXECUTING); missionRepository.saveAndFlush(mission); });
            log.info("Resumed mission execution {} (mission {})", executionId, execution.getMissionId());
            return new ResumePlan(toExecutionVm(execution, legs), cmds);
        });
        for (DroneCmd cmd : plan.commands()) {
            droneClientService.sendDroneCommand(cmd.droneId(), "RESUME", cmd.flightId(), "{\"reason\":\"Mission execution resumed by operator\"}");
        }
        return plan.vm();
    }

    @Override
    public MissionExecutionVm abortExecution(String executionId, MissionExecutionAbortPostVm abortVm) {
        String reason = (abortVm != null && abortVm.reason() != null && !abortVm.reason().isBlank())
                ? abortVm.reason().trim()
                : "Aborted by operator";

        record AbortPlan(MissionExecutionVm vm, List<String> flightIdsToAbort) {}

        // Commit ABORTED state BEFORE calling flightService.abortFlight over HTTP so returning
        // Kafka FLIGHT_CANCELLED events cannot deadlock against open row locks on mission_execution_leg.
        java.util.function.Supplier<AbortPlan> markAbortedTx = () -> {
            MissionExecution execution = lockExecution(executionId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId));

            if (execution.getStatus() == ExecutionStatus.COMPLETED
                    || execution.getStatus() == ExecutionStatus.ABORTED) {
                throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE,
                        "Cannot abort an already completed or aborted execution");
            }

            List<MissionExecutionLeg> legs = missionExecutionLegRepository != null
                    ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId)
                    : List.of();

            List<String> flightIds = new ArrayList<>();
            for (MissionExecutionLeg leg : legs) {
                if (leg.getStatus() == LegStatus.PLANNED
                        || leg.getStatus() == LegStatus.AUTHORIZED
                        || leg.getStatus() == LegStatus.ACTIVE
                        || leg.getStatus() == LegStatus.DIVERTED) {
                    if (leg.getFlightId() != null && !leg.getFlightId().isBlank()) {
                        flightIds.add(leg.getFlightId());
                    }
                    leg.setStatus(leg.getStatus() == LegStatus.ACTIVE || leg.getStatus() == LegStatus.DIVERTED
                            ? LegStatus.EMERGENCY_LANDING
                            : LegStatus.CANCELLED);
                    if (missionExecutionLegRepository != null) {
                        missionExecutionLegRepository.save(leg);
                    }
                }
            }

            execution.setStatus(ExecutionStatus.ABORTED);
            execution.setAbortReason(reason);
            execution.setCompletedAt(ZonedDateTime.now());
            missionExecutionRepository.saveAndFlush(execution);

            missionRepository.findById(execution.getMissionId()).ifPresent(mission -> {
                mission.setStatus(MissionStatus.ABORTED);
                missionRepository.saveAndFlush(mission);
            });

            log.warn("Aborted mission execution {} (mission {}): {}", executionId, execution.getMissionId(), reason);
            return new AbortPlan(toExecutionVm(execution, legs), flightIds);
        };

        AbortPlan plan = transactionTemplate != null
                ? transactionTemplate.execute(status -> markAbortedTx.get())
                : markAbortedTx.get();

        if (plan != null) {
            for (String flightId : plan.flightIdsToAbort()) {
                flightClientService.abortFlight(flightId, reason);
            }
            return plan.vm();
        }
        throw new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId);
    }

    @Override
    public MissionExecutionVm reassignLegDrone(
            String executionId,
            int legIndex,
            MissionExecutionReassignLegPostVm reassignVm) {
        record ReassignRead(MissionExecution execution, MissionExecutionLeg leg, boolean incidentRecovery, Mission mission, List<Waypoint> missionWps, List<MissionExecutionLeg> allLegs) {}
        ReassignRead snap = runInTransaction(() -> {
        MissionExecution execution = missionExecutionRepository.findById(executionId)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId));

        if (execution.getStatus() == ExecutionStatus.COMPLETED
                || execution.getStatus() == ExecutionStatus.ABORTED
                || execution.getStatus() == ExecutionStatus.FAILED) {
            throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE,
                    "Cannot reassign drone on a finished mission execution");
        }

        if (missionExecutionLegRepository == null) {
            throw new NotFoundException(MessageCode.EXECUTION_LEG_NOT_FOUND, "legIndex", String.valueOf(legIndex));
        }

        MissionExecutionLeg leg = missionExecutionLegRepository.findByExecutionIdAndLegIndex(executionId, legIndex)
                .orElseThrow(() -> new NotFoundException(MessageCode.EXECUTION_LEG_NOT_FOUND,
                        "legIndex", String.valueOf(legIndex)));

        boolean isIncidentRecovery = leg.getStatus() == LegStatus.CANCELLED
                || leg.getStatus() == LegStatus.EMERGENCY_LANDING
                || leg.getStatus() == LegStatus.DIVERTED;

        if (leg.getStatus() != LegStatus.PLANNED && leg.getStatus() != LegStatus.AUTHORIZED && !isIncidentRecovery) {
            throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE,
                    "Only PLANNED, AUTHORIZED, or failed/incident legs can be reassigned to a replacement drone");
        }

        Mission m = missionRepository.findById(execution.getMissionId()).orElse(null);
        List<Waypoint> wps = m != null ? waypointRepository.findByMissionIdOrderBySequenceAsc(execution.getMissionId()) : List.of();
        List<MissionExecutionLeg> loadedLegs = missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId);
        return new ReassignRead(execution, leg, isIncidentRecovery, m, wps, loadedLegs);
        });
        MissionExecution execution = snap.execution();
        MissionExecutionLeg leg = snap.leg();
        boolean isIncidentRecovery = snap.incidentRecovery();
        Mission mission = snap.mission();
        List<Waypoint> missionWps = snap.missionWps();
        List<MissionExecutionLeg> allLegs = snap.allLegs();

        String newDroneId = reassignVm.droneId().trim();
        DroneBriefVm drone = droneClientService.getDroneById(newDroneId)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", newDroneId));
        Map<String, HubBriefVm> hubMap = mission != null ? fetchRelevantHubs(mission, missionWps) : Map.of();
        List<MissionLegUtils.PlannedLegSpec> specs = mission != null
                ? MissionLegUtils.decomposeIntoLegs(mission, missionWps, hubMap)
                : List.of();
        double requiredPayloadKg = legIndex >= 0 && legIndex < specs.size()
                ? specs.get(legIndex).payloadWeightKg()
                : (mission != null && mission.getPayloadWeightKg() != null ? mission.getPayloadWeightKg() : 0.0);
        validateDroneAvailability(drone, newDroneId, requiredPayloadKg);

        if (drone.currentHubId() != null && !drone.currentHubId().isBlank()
                && leg.getDepartureHubId() != null && !leg.getDepartureHubId().equals(drone.currentHubId())) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                    "droneHubId", drone.currentHubId(),
                    "departureHubId", leg.getDepartureHubId());
        }

        if (isIncidentRecovery) {
            String prevFlightId = null;
            if (legIndex > 0) {
                for (MissionExecutionLeg candidate : allLegs) {
                    if (candidate.getLegIndex() == legIndex - 1 && candidate.getStatus() == LegStatus.COMPLETED) {
                        prevFlightId = candidate.getFlightId();
                        break;
                    }
                }
            }

            List<Waypoint> legWps = legIndex < specs.size() ? specs.get(legIndex).waypoints() : missionWps;
            long durationSec = legIndex < specs.size()
                    ? MissionLegUtils.computeLegDurationSeconds(specs.get(legIndex), drone, hubMap)
                    : 600L;

            ZonedDateTime depTime = ZonedDateTime.now().plusMinutes(2);
            ZonedDateTime arrTime = depTime.plusSeconds(durationSec);
            String flightNumber = BusinessCodeGenerator.generate(CodePatternRule.FLIGHT_NUMBER);
            String pilotId = execution.getPilotId() != null && !execution.getPilotId().isBlank()
                    ? execution.getPilotId()
                    : "SYSTEM_RECOVERY";

            FlightCreateRequestVm recoveryReq = createMissionProfileFlightRequest(
                    mission,
                    flightNumber,
                    newDroneId,
                    leg.getDepartureHubId(),
                    leg.getArrivalHubId(),
                    pilotId,
                    depTime,
                    arrTime,
                    extractCruisingAltitude(legWps),
                    "Recovery flight for leg " + (legIndex + 1) + " of execution " + executionId,
                    executionId,
                    legWps.stream().map(this::toFlightWaypointPayload).toList(),
                    execution.getMissionId(),
                    legIndex,
                    execution.getTotalLegs(),
                    prevFlightId,
                    requiredPayloadKg,
                    drone.currentBatteryPct() != null ? drone.currentBatteryPct() : 100.0,
                    0,
                    leg.getStopoverType() != null ? leg.getStopoverType().getValue() : StopoverType.NONE.getValue());

            FlightBriefVm recoveryFlight = flightClientService.createFlight(recoveryReq)
                    .orElseThrow(() -> new BadRequestException(MessageCode.FLIGHT_CREATION_FAILED,
                            "flightNumber", flightNumber));

            final FlightBriefVm createdRecovery = recoveryFlight;
            record RecoveryCommit(MissionExecutionVm vm, String nextFlightId) {}
            RecoveryCommit committed = runInTransaction(() -> {
                MissionExecution managedExec = transactionTemplate != null ? lockExecution(executionId).orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId)) : execution;
                MissionExecutionLeg managedLeg = transactionTemplate != null ? missionExecutionLegRepository.findByExecutionIdAndLegIndex(executionId, legIndex).orElseThrow(() -> new NotFoundException(MessageCode.EXECUTION_LEG_NOT_FOUND, "legIndex", String.valueOf(legIndex))) : leg;
                managedLeg.setFlightId(createdRecovery.id());
                managedLeg.setDroneId(newDroneId);
                managedLeg.setStatus(LegStatus.PLANNED);
                missionExecutionLegRepository.saveAndFlush(managedLeg);
                String nextFlightId = null;
                List<MissionExecutionLeg> curLegs = transactionTemplate != null ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId) : allLegs;
                for (MissionExecutionLeg nextLeg : curLegs) {
                    if (nextLeg.getLegIndex() == legIndex + 1 && (nextLeg.getStatus() == LegStatus.PLANNED || nextLeg.getStatus() == LegStatus.AUTHORIZED) && nextLeg.getFlightId() != null && !nextLeg.getFlightId().isBlank()) {
                        nextFlightId = nextLeg.getFlightId();
                        break;
                    }
                }
                managedExec.setErrorMessage(null);
                if (legIndex == 0) { managedExec.setPrimaryDroneId(newDroneId); }
                missionExecutionRepository.saveAndFlush(managedExec);
                List<MissionExecutionLeg> refreshedLegs = missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId);
                return new RecoveryCommit(toExecutionVm(managedExec, refreshedLegs), nextFlightId);
            });
            if (committed.nextFlightId() != null) {
                flightClientService.updateFlightLegPlan(committed.nextFlightId(), Map.of("dependsOnFlightId", createdRecovery.id()));
            }
            log.info("Created recovery flight {} for failed leg {} of execution {} with replacement drone {}", createdRecovery.id(), legIndex, executionId, newDroneId);
            return committed.vm();
        }
        if (leg.getFlightId() != null && !leg.getFlightId().isBlank()) {
            boolean updated = flightClientService.reassignFlightDrone(leg.getFlightId(), newDroneId);
            if (!updated) {
                throw new BadRequestException(MessageCode.FLIGHT_CREATION_FAILED, "Failed to update drone assignment in flight service for flight " + leg.getFlightId());
            }
        }
        MissionExecutionVm vm = runInTransaction(() -> {
            MissionExecution managedExec = transactionTemplate != null ? lockExecution(executionId).orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId)) : execution;
            MissionExecutionLeg managedLeg = transactionTemplate != null ? missionExecutionLegRepository.findByExecutionIdAndLegIndex(executionId, legIndex).orElseThrow(() -> new NotFoundException(MessageCode.EXECUTION_LEG_NOT_FOUND, "legIndex", String.valueOf(legIndex))) : leg;
            managedLeg.setDroneId(newDroneId);
            if (managedLeg.getStatus() == LegStatus.AUTHORIZED) { managedLeg.setStatus(LegStatus.PLANNED); }
            missionExecutionLegRepository.saveAndFlush(managedLeg);
            if (legIndex == 0) { managedExec.setPrimaryDroneId(newDroneId); missionExecutionRepository.saveAndFlush(managedExec); }
            List<MissionExecutionLeg> refreshedLegs = missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId);
            return toExecutionVm(managedExec, refreshedLegs);
        });
        log.info("Reassigned leg {} of execution {} to replacement drone {}", legIndex, executionId, newDroneId);
        return vm;
    }

    private Optional<MissionExecution> lockExecution(String executionId) {
        Optional<MissionExecution> locked = missionExecutionRepository.findByIdForUpdate(executionId);
        return locked.isPresent() ? locked : missionExecutionRepository.findById(executionId);
    }

    private boolean isEmptySameHubLoop(Mission mission, List<Waypoint> waypoints) {
        if (mission == null || waypoints == null || mission.getDepartureHubId() == null) {
            return false;
        }
        if (!mission.getDepartureHubId().equals(mission.getArrivalHubId())) {
            return false;
        }
        return waypoints.size() <= 2
                && waypoints.stream().allMatch(w -> w.getWaypointType() == WaypointType.HUB
                        && (w.getStopoverType() == null || w.getStopoverType() == StopoverType.NONE));
    }

    @Override
    public void handleFlightLifecycleEvent(FlightLifecycleEvent event) {
        if (event == null || event.eventType() == null) {
            return;
        }
        record DownstreamDepartureSync(String flightId, String divertedHubId) {}
        DownstreamDepartureSync sync = runInTransaction(() -> {
        DownstreamDepartureSync deferredSync = null;
        String executionId = event.executionId();
        MissionExecutionLeg leg = null;
        if (missionExecutionLegRepository != null && event.flightId() != null) {
            leg = missionExecutionLegRepository.findByFlightId(event.flightId()).orElse(null);
            if (leg != null && (executionId == null || executionId.isBlank())) {
                executionId = leg.getExecutionId();
            }
        }
        if (executionId == null || executionId.isBlank()) {
            return null;
        }

        // Always lock parent mission_execution row first to prevent cross-table row lock deadlocks
        // with concurrent HTTP abort/pause/resume/reassign transactions.
        Optional<MissionExecution> execOpt = lockExecution(executionId);
        if (execOpt.isEmpty()) {
            return null;
        }
        if (missionExecutionLegRepository != null && event.flightId() != null) {
            leg = missionExecutionLegRepository.findByFlightId(event.flightId()).orElse(leg);
        }
        MissionExecution execution = execOpt.get();
        if (execution.getStatus() == ExecutionStatus.COMPLETED
                || execution.getStatus() == ExecutionStatus.ABORTED
                || execution.getStatus() == ExecutionStatus.FAILED) {
            log.debug("Ignoring flight lifecycle event [{}] for already terminal execution {} (status={})",
                    event.eventType(), executionId, execution.getStatus());
            return null;
        }

        switch (event.eventType()) {
            case FlightLifecycleEvent.FLIGHT_AUTHORIZED -> {
                if (leg != null && leg.getStatus() == LegStatus.PLANNED) {
                    leg.setStatus(LegStatus.AUTHORIZED);
                    missionExecutionLegRepository.save(leg);
                }
            }
            case FlightLifecycleEvent.FLIGHT_STARTED -> {
                if (leg != null) {
                    leg.setStatus(LegStatus.ACTIVE);
                    missionExecutionLegRepository.save(leg);
                    execution.setCurrentLegIndex(leg.getLegIndex());
                } else if (event.legIndex() != null) {
                    execution.setCurrentLegIndex(event.legIndex());
                }
                if (execution.getStatus() != ExecutionStatus.IN_PROGRESS) {
                    execution.setStatus(ExecutionStatus.IN_PROGRESS);
                }
                missionExecutionRepository.save(execution);
            }
            case FlightLifecycleEvent.FLIGHT_WAYPOINT_REACHED -> {
                Integer wpIdx = event.waypointIndex();
                if (wpIdx != null) {
                    execution.setCurrentWaypointIndex(wpIdx);
                }
                int completedWps = execution.getCompletedWaypoints() != null ? execution.getCompletedWaypoints() : 0;
                execution.setCompletedWaypoints(completedWps + 1);

                List<Map<String, Object>> logs = execution.getWaypointLogs() != null
                        ? new ArrayList<>(execution.getWaypointLogs())
                        : new ArrayList<>();
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("flightId", event.flightId());
                entry.put("legIndex", leg != null ? leg.getLegIndex() : event.legIndex());
                entry.put("waypointIndex", wpIdx);
                entry.put("reachedAt", event.timestamp() != null ? event.timestamp().toString() : ZonedDateTime.now().toString());
                if (Boolean.TRUE.equals(event.waitForConfirmation())) {
                    entry.put("waitForConfirmation", true);
                }
                logs.add(entry);
                execution.setWaypointLogs(logs);
                missionExecutionRepository.save(execution);
                log.info("Execution {} reached waypoint {} on flight {} (total completed waypoints: {})",
                        executionId, wpIdx, event.flightId(), execution.getCompletedWaypoints());
            }
            case FlightLifecycleEvent.FLIGHT_COMPLETED -> {
                if (leg != null) {
                    leg.setStatus(LegStatus.COMPLETED);
                    missionExecutionLegRepository.save(leg);
                }
                List<MissionExecutionLeg> allLegs = missionExecutionLegRepository != null
                        ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId)
                        : List.of();
                int completedCount;
                boolean allCompleted;
                if (!allLegs.isEmpty()) {
                    completedCount = (int) allLegs.stream().filter(l -> l.getStatus() == LegStatus.COMPLETED).count();
                    allCompleted = completedCount >= allLegs.size();
                } else {
                    completedCount = (execution.getCompletedLegs() != null ? execution.getCompletedLegs() : 0) + 1;
                    int total = execution.getTotalLegs() != null ? execution.getTotalLegs() : 1;
                    allCompleted = completedCount >= total;
                }
                execution.setCompletedLegs(completedCount);
                if (allCompleted) {
                    execution.setStatus(ExecutionStatus.COMPLETED);
                    execution.setCompletedAt(ZonedDateTime.now());
                    missionRepository.findById(execution.getMissionId()).ifPresent(mission -> {
                        if (mission.getScheduleType() == MissionScheduleType.RECURRING
                                && mission.getRecurringPattern() != null
                                && !mission.getRecurringPattern().isBlank()) {
                            Optional<ZonedDateTime> nextRun = computeNextRecurringTime(mission.getRecurringPattern());
                            if (nextRun.isPresent()) {
                                mission.setScheduledAt(nextRun.get());
                                mission.setStatus(MissionStatus.SCHEDULED);
                                log.info("Recurring mission {} rescheduled for next cycle at {}",
                                        mission.getId(), nextRun.get());
                            } else {
                                mission.setStatus(MissionStatus.COMPLETED);
                            }
                        } else {
                            mission.setStatus(MissionStatus.COMPLETED);
                        }
                        missionRepository.save(mission);
                    });
                    log.info("Mission {} execution {} COMPLETED (all {} leg(s) completed)",
                            execution.getMissionId(), executionId, completedCount);
                }
                missionExecutionRepository.save(execution);
            }
            case FlightLifecycleEvent.FLIGHT_DIVERTED,
                    FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING,
                    FlightLifecycleEvent.FLIGHT_CANCELLED,
                    FlightLifecycleEvent.FLIGHT_REJECTED -> {
                LegStatus targetLegStatus = switch (event.eventType()) {
                    case FlightLifecycleEvent.FLIGHT_DIVERTED -> LegStatus.DIVERTED;
                    case FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING -> LegStatus.EMERGENCY_LANDING;
                    default -> LegStatus.CANCELLED;
                };
                if (leg != null) {
                    leg.setStatus(targetLegStatus);
                    if (FlightLifecycleEvent.FLIGHT_DIVERTED.equals(event.eventType())
                            && event.actualLandingHubId() != null && !event.actualLandingHubId().isBlank()) {
                        leg.setArrivalHubId(event.actualLandingHubId().trim());
                    }
                    missionExecutionLegRepository.save(leg);
                }

                List<MissionExecutionLeg> allLegs = missionExecutionLegRepository != null
                        ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId)
                        : List.of();

                if (FlightLifecycleEvent.FLIGHT_DIVERTED.equals(event.eventType())
                        && leg != null
                        && event.actualLandingHubId() != null
                        && !event.actualLandingHubId().isBlank()) {
                    String divertedHubId = event.actualLandingHubId().trim();
                    int nextIdx = leg.getLegIndex() + 1;
                    for (MissionExecutionLeg nextLeg : allLegs) {
                        if (nextLeg.getLegIndex() == nextIdx
                                && (nextLeg.getStatus() == LegStatus.PLANNED || nextLeg.getStatus() == LegStatus.AUTHORIZED)) {
                            nextLeg.setDepartureHubId(divertedHubId);
                            if (nextLeg.getStatus() == LegStatus.AUTHORIZED) {
                                nextLeg.setStatus(LegStatus.PLANNED);
                            }
                            missionExecutionLegRepository.save(nextLeg);
                            if (nextLeg.getFlightId() != null && !nextLeg.getFlightId().isBlank()) {
                                deferredSync = new DownstreamDepartureSync(nextLeg.getFlightId(), divertedHubId);
                            }
                            log.info("Updated downstream leg {} departureHubId to diverted hub {} for execution {}",
                                    nextIdx, divertedHubId, executionId);
                            break;
                        }
                    }
                }

                boolean hasRemainingPlannedLegs = allLegs.stream()
                        .anyMatch(l -> l.getStatus() == LegStatus.PLANNED || l.getStatus() == LegStatus.AUTHORIZED);

                String detail = String.format("Flight %s ended with %s%s",
                        event.flightNumber() != null ? event.flightNumber() : event.flightId(),
                        event.eventType(),
                        event.reason() != null ? ": " + event.reason() : "");
                execution.setErrorMessage(detail);

                if (hasRemainingPlannedLegs) {
                    execution.setStatus(ExecutionStatus.PAUSED);
                    execution.setPausedAt(ZonedDateTime.now());
                    missionRepository.findById(execution.getMissionId()).ifPresent(mission -> {
                        mission.setStatus(MissionStatus.PAUSED);
                        missionRepository.save(mission);
                    });
                    log.warn(
                            "Execution {} paused after leg incident so operator can recover/reassign replacement drone or abort: {}",
                            executionId, detail);
                } else {
                    ExecutionStatus finalExecStatus = FlightLifecycleEvent.FLIGHT_CANCELLED.equals(event.eventType())
                            || FlightLifecycleEvent.FLIGHT_REJECTED.equals(event.eventType())
                                    ? ExecutionStatus.ABORTED
                                    : ExecutionStatus.FAILED;
                    MissionStatus finalMissionStatus = finalExecStatus == ExecutionStatus.ABORTED
                            ? MissionStatus.ABORTED
                            : MissionStatus.FAILED;
                    execution.setStatus(finalExecStatus);
                    execution.setCompletedAt(ZonedDateTime.now());
                    missionRepository.findById(execution.getMissionId()).ifPresent(mission -> {
                        mission.setStatus(finalMissionStatus);
                        missionRepository.save(mission);
                    });
                    log.warn("Execution {} transitioned to {}: {}", executionId, finalExecStatus, detail);
                }
                missionExecutionRepository.save(execution);
            }
            default -> log.debug("Ignoring flight event type {}", event.eventType());
        }
        return deferredSync;
        });
        if (sync != null) {
            flightClientService.updateFlightLegPlan(sync.flightId(), Map.of("departureHubId", sync.divertedHubId()));
        }
    }

    private Optional<ZonedDateTime> computeNextRecurringTime(String cronPattern) {
        try {
            CronExpression cron = CronExpression.parse(cronPattern.trim());
            return Optional.ofNullable(cron.next(ZonedDateTime.now()));
        } catch (IllegalArgumentException ex) {
            log.warn("Invalid recurring cron pattern '{}': {}", cronPattern, ex.getMessage());
            return Optional.empty();
        }
    }

    private DroneBriefVm resolveReferenceDroneForPlanSplit(Mission mission) {
        if (droneClientService == null || mission.getDroneId() == null || mission.getDroneId().isBlank()) {
            return null;
        }
        return droneClientService.getDroneById(mission.getDroneId().trim()).orElse(null);
    }

    private DroneBriefVm resolveReferenceDroneForSplit(Mission mission, MissionExecutePostVm postVm) {
        String requestedId = (postVm.droneId() != null && !postVm.droneId().isBlank())
                ? postVm.droneId().trim()
                : (mission.getDroneId() != null && !mission.getDroneId().isBlank() ? mission.getDroneId().trim() : null);
        if (requestedId == null || Boolean.TRUE.equals(postVm.autoAssign())) {
            return null;
        }
        return droneClientService.getDroneById(requestedId).orElse(null);
    }

    private ExecutionMode resolveExecutionMode(
            MissionExecutePostVm postVm,
            List<MissionLegUtils.PlannedLegSpec> legs) {
        if (postVm.executionMode() != null) {
            return postVm.executionMode();
        }
        if (postVm.legAssignments() != null && !postVm.legAssignments().isEmpty()) {
            return ExecutionMode.MULTI_DRONE_RELAY;
        }
        boolean hasRelayStop = legs.stream().anyMatch(l -> l.stopoverType() == StopoverType.RELAY_HANDOFF);
        return hasRelayStop ? ExecutionMode.MULTI_DRONE_RELAY : ExecutionMode.SAME_DRONE_SEQUENTIAL;
    }

    private record ResolvedAssignments(
            Map<Integer, String> legDroneIds,
            Map<Integer, DroneBriefVm> legDrones
    ) {
    }

    private ResolvedAssignments resolveLegDroneAssignments(
            Mission mission,
            MissionExecutePostVm postVm,
            ExecutionMode mode,
            List<MissionLegUtils.PlannedLegSpec> legs,
            Map<String, HubBriefVm> hubMap,
            ZonedDateTime initialDepartureTime,
            DroneBriefVm preloadedRefDrone) {
        Map<Integer, String> assignments = new HashMap<>();
        Map<Integer, DroneBriefVm> drones = new HashMap<>();

        if (mode == ExecutionMode.MULTI_DRONE_RELAY) {
            return resolveMultiDroneRelayAssignments(mission, postVm, legs, hubMap, initialDepartureTime);
        }

        String singleDroneId;
        DroneBriefVm singleDrone = null;
        double maxRequiredPayload = legs.stream()
                .mapToDouble(MissionLegUtils.PlannedLegSpec::payloadWeightKg)
                .max()
                .orElse(mission.getPayloadWeightKg() != null ? mission.getPayloadWeightKg() : 0.0);

        String requestedDroneId = (postVm.droneId() != null && !postVm.droneId().isBlank())
                ? postVm.droneId().trim()
                : (mission.getDroneId() != null && !mission.getDroneId().isBlank()
                        ? mission.getDroneId().trim()
                        : null);

        String firstDepartureHub = !legs.isEmpty() ? legs.getFirst().departureHubId() : mission.getDepartureHubId();
        if (Boolean.TRUE.equals(postVm.autoAssign()) || requestedDroneId == null) {
            ScoredDroneCandidateVm bestCandidate = fleetScoringService.getBestCandidate(mission, legs);
            singleDroneId = bestCandidate.droneId();
            if (firstDepartureHub != null && !firstDepartureHub.isBlank()) {
                List<DroneBriefVm> hubDrones = droneClientService.getAvailableDronesAtHub(firstDepartureHub);
                if (hubDrones != null) {
                    for (DroneBriefVm candidate : hubDrones) {
                        if (candidate != null && singleDroneId.equals(candidate.id())) {
                            singleDrone = candidate;
                            break;
                        }
                    }
                }
            }
            log.info("Auto-assigned candidate drone {} ({}) with score {} for mission {}",
                    singleDroneId, bestCandidate.registrationNumber(), bestCandidate.finalScore(), mission.getId());
        } else {
            singleDroneId = requestedDroneId;
            singleDrone = (preloadedRefDrone != null && singleDroneId.equals(preloadedRefDrone.id()))
                    ? preloadedRefDrone
                    : droneClientService.getDroneById(singleDroneId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", singleDroneId));
            validateDroneAvailability(singleDrone, singleDroneId, maxRequiredPayload);
            if (singleDrone.currentHubId() != null && !singleDrone.currentHubId().isBlank()
                    && firstDepartureHub != null && !firstDepartureHub.equals(singleDrone.currentHubId())) {
                throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                        "droneHubId", singleDrone.currentHubId(),
                        "departureHubId", firstDepartureHub);
            }
        }

        for (MissionLegUtils.PlannedLegSpec leg : legs) {
            assignments.put(leg.legIndex(), singleDroneId);
            if (singleDrone != null) {
                drones.put(leg.legIndex(), singleDrone);
            }
        }
        return new ResolvedAssignments(assignments, drones);
    }

    private ResolvedAssignments resolveMultiDroneRelayAssignments(
            Mission mission,
            MissionExecutePostVm postVm,
            List<MissionLegUtils.PlannedLegSpec> legs,
            Map<String, HubBriefVm> hubMap,
            ZonedDateTime initialDepartureTime) {
        Map<Integer, String> explicit = new HashMap<>();
        if (postVm.legAssignments() != null) {
            for (LegDroneAssignmentVm item : postVm.legAssignments()) {
                if (item != null && item.droneId() != null && !item.droneId().isBlank()) {
                    explicit.put(item.legIndex(), item.droneId().trim());
                }
            }
        }

        Map<String, DroneBriefVm> droneCatalog = new LinkedHashMap<>();
        boolean allExplicit = !legs.isEmpty() && legs.stream().allMatch(l -> explicit.containsKey(l.legIndex()));
        if (allExplicit) {
            return resolveAllExplicitRelayAssignments(legs, explicit, hubMap, initialDepartureTime, droneCatalog);
        }

        int legCount = legs.size();
        ZonedDateTime[] legDepTimes = new ZonedDateTime[legCount];
        ZonedDateTime[] legReadyAfter = new ZonedDateTime[legCount];
        ZonedDateTime cursorTime = initialDepartureTime;
        Map<String, String> explicitProjectedHub = new HashMap<>();
        Map<String, ZonedDateTime> explicitBusyUntil = new HashMap<>();

        for (int i = 0; i < legCount; i++) {
            MissionLegUtils.PlannedLegSpec leg = legs.get(i);
            String pinnedId = explicit.get(leg.legIndex());
            DroneBriefVm pinnedDrone = null;
            if (pinnedId != null) {
                pinnedDrone = fetchAndCacheDrone(pinnedId, droneCatalog);
                validateDroneAvailability(pinnedDrone, pinnedId, leg.payloadWeightKg());
                String prevHub = explicitProjectedHub.get(pinnedId);
                if (prevHub != null && leg.departureHubId() != null && !leg.departureHubId().equals(prevHub)) {
                    throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                            "droneHubId", prevHub,
                            "departureHubId", leg.departureHubId());
                }
                if (prevHub == null && i == 0 && pinnedDrone.currentHubId() != null && !pinnedDrone.currentHubId().isBlank()
                        && leg.departureHubId() != null && !leg.departureHubId().equals(pinnedDrone.currentHubId())) {
                    throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                            "droneHubId", pinnedDrone.currentHubId(),
                            "departureHubId", leg.departureHubId());
                }
                ZonedDateTime busyUntil = explicitBusyUntil.get(pinnedId);
                if (busyUntil != null && busyUntil.isAfter(cursorTime)) {
                    throw new BadRequestException(MessageCode.DRONE_SCHEDULE_CONFLICT, "droneId", pinnedId);
                }
            }
            long durSec = MissionLegUtils.computeLegDurationSeconds(leg, pinnedDrone, hubMap);
            int turnaroundMin = leg.stopoverType() == StopoverType.NONE ? 0 : Math.max(0, leg.groundTimeMinutes());
            legDepTimes[i] = cursorTime;
            legReadyAfter[i] = cursorTime.plusSeconds(durSec).plusMinutes(turnaroundMin);
            if (pinnedId != null) {
                explicitProjectedHub.put(pinnedId, leg.arrivalHubId());
                explicitBusyUntil.put(pinnedId, legReadyAfter[i]);
            }
            cursorTime = legReadyAfter[i];
        }

        Map<String, List<DroneBriefVm>> dronesByHub = new LinkedHashMap<>();
        for (MissionLegUtils.PlannedLegSpec leg : legs) {
            String depHubId = leg.departureHubId();
            if (depHubId != null && !depHubId.isBlank() && !dronesByHub.containsKey(depHubId)) {
                List<DroneBriefVm> fetched = droneClientService.getAvailableDronesAtHub(depHubId);
                List<DroneBriefVm> safeList = fetched != null ? fetched : List.of();
                dronesByHub.put(depHubId, safeList);
                for (DroneBriefVm d : safeList) {
                    if (d != null && d.id() != null) {
                        droneCatalog.putIfAbsent(d.id(), d);
                    }
                }
            }
        }

        List<String> reqCaps = mission.getRequiredCapabilities();
        boolean hasReqCaps = reqCaps != null && !reqCaps.isEmpty();
        Set<String> normalizedReqCaps = normalizeCapabilitySet(reqCaps);

        List<String> droneIds = new ArrayList<>();
        Map<String, Integer> droneIndexById = new LinkedHashMap<>();
        for (String id : droneCatalog.keySet()) {
            droneIndexById.put(id, droneIds.size());
            droneIds.add(id);
        }

        List<Map<Integer, Long>> directScoresByLeg = new ArrayList<>(legCount);
        Map<String, Double> fallbackMaxPayload = new HashMap<>();
        for (int i = 0; i < legCount; i++) {
            MissionLegUtils.PlannedLegSpec leg = legs.get(i);
            Map<Integer, Long> legScoreMap = new LinkedHashMap<>();
            directScoresByLeg.add(legScoreMap);
            String pinnedId = explicit.get(leg.legIndex());
            if (pinnedId != null) {
                DroneBriefVm pinned = droneCatalog.get(pinnedId);
                int dIdx = droneIndexById.computeIfAbsent(pinnedId, id -> {
                    droneIds.add(id);
                    return droneIds.size() - 1;
                });
                boolean atHub = pinned == null || pinned.currentHubId() == null || pinned.currentHubId().isBlank()
                        || Objects.equals(pinned.currentHubId(), leg.departureHubId());
                if (atHub) {
                    legScoreMap.put(dIdx, 10_000L);
                }
                continue;
            }
            List<DroneBriefVm> hubDrones = leg.departureHubId() != null
                    ? dronesByHub.getOrDefault(leg.departureHubId(), List.of())
                    : List.of();
            List<ScoredDroneCandidateVm> scored;
            if (!hubDrones.isEmpty()) {
                scored = fleetScoringService.scoreDronesForLeg(leg, hubDrones, reqCaps);
            } else {
                scored = hasReqCaps
                        ? fleetScoringService.scoreCandidateDronesForLeg(leg, reqCaps)
                        : fleetScoringService.scoreCandidateDronesForLeg(leg);
            }
            if (scored != null) {
                for (ScoredDroneCandidateVm cand : scored) {
                    if (cand == null || !cand.eligible() || cand.droneId() == null || cand.droneId().isBlank()) {
                        continue;
                    }
                    String cId = cand.droneId().trim();
                    int dIdx = droneIndexById.computeIfAbsent(cId, id -> {
                        droneIds.add(id);
                        return droneIds.size() - 1;
                    });
                    if (cand.maxPayloadKg() != null) {
                        fallbackMaxPayload.putIfAbsent(cId, cand.maxPayloadKg());
                    }
                    long scaled = Math.round(Math.max(0.0, cand.finalScore()) * 100.0);
                    legScoreMap.put(dIdx, scaled);
                }
            }
        }

        int[] assignedDroneIdxByLeg = solveRelayMcmfWithValidation(
                legs, explicit, droneIds, droneCatalog, fallbackMaxPayload,
                normalizedReqCaps, directScoresByLeg, legDepTimes, legReadyAfter);
        if (assignedDroneIdxByLeg == null) {
            throw new BadRequestException(
                    MessageCode.DRONE_NOT_AVAILABLE,
                    "No conflict-free eligible drone assignment available for mission " + mission.getId());
        }

        Map<Integer, String> assignments = new HashMap<>();
        Map<Integer, DroneBriefVm> drones = new HashMap<>();
        for (int i = 0; i < legCount; i++) {
            MissionLegUtils.PlannedLegSpec leg = legs.get(i);
            String assignedId = droneIds.get(assignedDroneIdxByLeg[i]);
            assignments.put(leg.legIndex(), assignedId);
            DroneBriefVm brief = droneCatalog.get(assignedId);
            if (brief != null) {
                drones.put(leg.legIndex(), brief);
            }
        }
        return new ResolvedAssignments(assignments, drones);
    }

    private ResolvedAssignments resolveAllExplicitRelayAssignments(
            List<MissionLegUtils.PlannedLegSpec> legs,
            Map<Integer, String> explicit,
            Map<String, HubBriefVm> hubMap,
            ZonedDateTime initialDepartureTime,
            Map<String, DroneBriefVm> droneCatalog) {
        Map<Integer, String> assignments = new HashMap<>();
        Map<Integer, DroneBriefVm> drones = new HashMap<>();
        Map<String, String> projectedHubByDrone = new HashMap<>();
        Map<String, ZonedDateTime> busyUntilByDrone = new HashMap<>();
        ZonedDateTime cursorTime = initialDepartureTime;

        for (MissionLegUtils.PlannedLegSpec leg : legs) {
            String explicitDroneId = explicit.get(leg.legIndex());
            DroneBriefVm selectedDrone = fetchAndCacheDrone(explicitDroneId, droneCatalog);
            validateDroneAvailability(selectedDrone, explicitDroneId, leg.payloadWeightKg());

            String effectiveHub = projectedHubByDrone.getOrDefault(explicitDroneId, selectedDrone.currentHubId());
            if (effectiveHub != null && !effectiveHub.isBlank()
                    && leg.departureHubId() != null && !leg.departureHubId().equals(effectiveHub)) {
                throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                        "droneHubId", effectiveHub,
                        "departureHubId", leg.departureHubId());
            }
            ZonedDateTime busyUntil = busyUntilByDrone.get(explicitDroneId);
            if (busyUntil != null && busyUntil.isAfter(cursorTime)) {
                throw new BadRequestException(MessageCode.DRONE_SCHEDULE_CONFLICT, "droneId", explicitDroneId);
            }

            long durSec = MissionLegUtils.computeLegDurationSeconds(leg, selectedDrone, hubMap);
            ZonedDateTime legArr = cursorTime.plusSeconds(durSec);
            int turnaroundMin = leg.stopoverType() == StopoverType.NONE ? 0 : Math.max(0, leg.groundTimeMinutes());
            projectedHubByDrone.put(explicitDroneId, leg.arrivalHubId());
            busyUntilByDrone.put(explicitDroneId, legArr.plusMinutes(turnaroundMin));
            cursorTime = legArr.plusMinutes(turnaroundMin);

            assignments.put(leg.legIndex(), explicitDroneId);
            drones.put(leg.legIndex(), selectedDrone);
        }
        return new ResolvedAssignments(assignments, drones);
    }

    private DroneBriefVm fetchAndCacheDrone(String droneId, Map<String, DroneBriefVm> droneCatalog) {
        DroneBriefVm cached = droneCatalog.get(droneId);
        if (cached != null) {
            return cached;
        }
        DroneBriefVm fetched = droneClientService.getDroneById(droneId)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", droneId));
        droneCatalog.put(droneId, fetched);
        return fetched;
    }

    private static Set<String> normalizeCapabilitySet(List<String> requiredCapabilities) {
        if (requiredCapabilities == null || requiredCapabilities.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new HashSet<>();
        for (String cap : requiredCapabilities) {
            if (cap != null && !cap.isBlank()) {
                normalized.add(cap.trim().toLowerCase(Locale.ROOT));
            }
        }
        return normalized;
    }

    private static final long MCMF_LEG_COVER_BONUS = 1_000_000L;
    private static final long MCMF_CHAIN_COST = 500L;
    private static final int MCMF_MAX_BRANCH_NODES = 64;

    private static final class McmfEdge {
        final int to;
        final int rev;
        int cap;
        final long cost;

        McmfEdge(int to, int rev, int cap, long cost) {
            this.to = to;
            this.rev = rev;
            this.cap = cap;
            this.cost = cost;
        }
    }

    private record McmfSolution(long totalCost, int coveredLegs, int[] droneByLeg, List<List<Integer>> chainsByDrone) {
    }

    private record ChainConflict(int droneIdx, int startLeg, int prevLeg, int badLeg) {
    }

    private int[] solveRelayMcmfWithValidation(
            List<MissionLegUtils.PlannedLegSpec> legs,
            Map<Integer, String> explicit,
            List<String> droneIds,
            Map<String, DroneBriefVm> droneCatalog,
            Map<String, Double> fallbackMaxPayload,
            Set<String> normalizedReqCaps,
            List<Map<Integer, Long>> directScoresByLeg,
            ZonedDateTime[] legDepTimes,
            ZonedDateTime[] legReadyAfter) {
        int legCount = legs.size();
        int droneCount = droneIds.size();
        if (legCount == 0 || droneCount == 0) {
            return null;
        }

        boolean[][] baseChainAllowed = new boolean[legCount][legCount];
        for (int i = 0; i < legCount; i++) {
            String arrHub = legs.get(i).arrivalHubId();
            if (arrHub == null || arrHub.isBlank()) {
                continue;
            }
            for (int j = i + 1; j < legCount; j++) {
                if (arrHub.equals(legs.get(j).departureHubId()) && !legReadyAfter[i].isAfter(legDepTimes[j])) {
                    baseChainAllowed[i][j] = true;
                }
            }
        }

        record BranchState(Set<Long> forbiddenDirect, Set<Long> forbiddenChain, McmfSolution solution) {
        }

        McmfSolution root = runRelayMcmf(legCount, droneCount, directScoresByLeg, baseChainAllowed, Set.of(), Set.of());
        if (root.coveredLegs() < legCount) {
            return null;
        }

        PriorityQueue<BranchState> queue = new PriorityQueue<>(Comparator.comparingLong(b -> b.solution().totalCost()));
        queue.add(new BranchState(Set.of(), Set.of(), root));
        int explored = 0;

        while (!queue.isEmpty() && explored < MCMF_MAX_BRANCH_NODES) {
            BranchState cur = queue.poll();
            explored++;
            ChainConflict conflict = findFirstChainConflict(
                    cur.solution(), legs, explicit, droneIds, droneCatalog, fallbackMaxPayload, normalizedReqCaps);
            if (conflict == null) {
                return cur.solution().droneByLeg();
            }

            long directKey = (((long) conflict.droneIdx()) << 32) | (conflict.startLeg() & 0xffffffffL);
            if (!cur.forbiddenDirect().contains(directKey)) {
                Set<Long> nextDirect = new HashSet<>(cur.forbiddenDirect());
                nextDirect.add(directKey);
                McmfSolution sol = runRelayMcmf(
                        legCount, droneCount, directScoresByLeg, baseChainAllowed, nextDirect, cur.forbiddenChain());
                if (sol.coveredLegs() == legCount) {
                    queue.add(new BranchState(nextDirect, cur.forbiddenChain(), sol));
                }
            }

            if (conflict.prevLeg() >= 0) {
                long chainKey = (((long) conflict.prevLeg()) << 32) | (conflict.badLeg() & 0xffffffffL);
                if (!cur.forbiddenChain().contains(chainKey)) {
                    Set<Long> nextChain = new HashSet<>(cur.forbiddenChain());
                    nextChain.add(chainKey);
                    McmfSolution sol = runRelayMcmf(
                            legCount, droneCount, directScoresByLeg, baseChainAllowed, cur.forbiddenDirect(), nextChain);
                    if (sol.coveredLegs() == legCount) {
                        queue.add(new BranchState(cur.forbiddenDirect(), nextChain, sol));
                    }
                }
            }
        }
        return null;
    }

    private McmfSolution runRelayMcmf(
            int legCount,
            int droneCount,
            List<Map<Integer, Long>> directScoresByLeg,
            boolean[][] baseChainAllowed,
            Set<Long> forbiddenDirect,
            Set<Long> forbiddenChain) {
        int source = 0;
        int droneOffset = 1;
        int legInOffset = droneOffset + droneCount;
        int legOutOffset = legInOffset + legCount;
        int sink = legOutOffset + legCount;
        int nodeCount = sink + 1;

        List<List<McmfEdge>> graph = new ArrayList<>(nodeCount);
        for (int v = 0; v < nodeCount; v++) {
            graph.add(new ArrayList<>());
        }

        for (int d = 0; d < droneCount; d++) {
            addMcmfEdge(graph, source, droneOffset + d, 1, 0L);
        }
        for (int i = 0; i < legCount; i++) {
            addMcmfEdge(graph, legInOffset + i, legOutOffset + i, 1, -MCMF_LEG_COVER_BONUS);
            addMcmfEdge(graph, legOutOffset + i, sink, 1, 0L);
            for (Map.Entry<Integer, Long> entry : directScoresByLeg.get(i).entrySet()) {
                int d = entry.getKey();
                long directKey = (((long) d) << 32) | (i & 0xffffffffL);
                if (!forbiddenDirect.contains(directKey)) {
                    addMcmfEdge(graph, droneOffset + d, legInOffset + i, 1, -entry.getValue());
                }
            }
        }
        for (int i = 0; i < legCount; i++) {
            for (int j = i + 1; j < legCount; j++) {
                if (baseChainAllowed[i][j]) {
                    long chainKey = (((long) i) << 32) | (j & 0xffffffffL);
                    if (!forbiddenChain.contains(chainKey)) {
                        addMcmfEdge(graph, legOutOffset + i, legInOffset + j, 1, MCMF_CHAIN_COST);
                    }
                }
            }
        }

        long totalCost = 0L;
        long[] dist = new long[nodeCount];
        int[] prevNode = new int[nodeCount];
        int[] prevEdge = new int[nodeCount];
        boolean[] inQueue = new boolean[nodeCount];
        ArrayDeque<Integer> q = new ArrayDeque<>();

        while (true) {
            Arrays.fill(dist, Long.MAX_VALUE / 4);
            Arrays.fill(prevNode, -1);
            Arrays.fill(inQueue, false);
            dist[source] = 0L;
            q.clear();
            q.add(source);
            inQueue[source] = true;

            while (!q.isEmpty()) {
                int u = q.poll();
                inQueue[u] = false;
                List<McmfEdge> edges = graph.get(u);
                for (int ei = 0; ei < edges.size(); ei++) {
                    McmfEdge e = edges.get(ei);
                    if (e.cap > 0 && dist[u] + e.cost < dist[e.to]) {
                        dist[e.to] = dist[u] + e.cost;
                        prevNode[e.to] = u;
                        prevEdge[e.to] = ei;
                        if (!inQueue[e.to]) {
                            q.add(e.to);
                            inQueue[e.to] = true;
                        }
                    }
                }
            }

            if (prevNode[sink] == -1 || dist[sink] >= 0L) {
                break;
            }
            totalCost += dist[sink];
            for (int v = sink; v != source; v = prevNode[v]) {
                int u = prevNode[v];
                McmfEdge fwd = graph.get(u).get(prevEdge[v]);
                fwd.cap -= 1;
                graph.get(v).get(fwd.rev).cap += 1;
            }
        }

        int[] droneByLeg = new int[legCount];
        Arrays.fill(droneByLeg, -1);
        List<List<Integer>> chainsByDrone = new ArrayList<>(droneCount);
        int covered = 0;

        for (int d = 0; d < droneCount; d++) {
            List<Integer> chain = new ArrayList<>();
            chainsByDrone.add(chain);
            int curLeg = -1;
            for (McmfEdge e : graph.get(droneOffset + d)) {
                if (e.to >= legInOffset && e.to < legOutOffset && e.cap == 0) {
                    curLeg = e.to - legInOffset;
                    break;
                }
            }
            while (curLeg >= 0) {
                chain.add(curLeg);
                droneByLeg[curLeg] = d;
                covered++;
                int nextLeg = -1;
                for (McmfEdge e : graph.get(legOutOffset + curLeg)) {
                    if (e.to >= legInOffset && e.to < legOutOffset && e.cap == 0) {
                        nextLeg = e.to - legInOffset;
                        break;
                    }
                }
                curLeg = nextLeg;
            }
        }

        return new McmfSolution(totalCost, covered, droneByLeg, chainsByDrone);
    }

    private static void addMcmfEdge(List<List<McmfEdge>> graph, int u, int v, int cap, long cost) {
        McmfEdge fwd = new McmfEdge(v, graph.get(v).size(), cap, cost);
        McmfEdge bwd = new McmfEdge(u, graph.get(u).size(), 0, -cost);
        graph.get(u).add(fwd);
        graph.get(v).add(bwd);
    }

    private ChainConflict findFirstChainConflict(
            McmfSolution solution,
            List<MissionLegUtils.PlannedLegSpec> legs,
            Map<Integer, String> explicit,
            List<String> droneIds,
            Map<String, DroneBriefVm> droneCatalog,
            Map<String, Double> fallbackMaxPayload,
            Set<String> normalizedReqCaps) {
        for (int d = 0; d < solution.chainsByDrone().size(); d++) {
            List<Integer> chain = solution.chainsByDrone().get(d);
            if (chain.isEmpty()) {
                continue;
            }
            String droneId = droneIds.get(d);
            DroneBriefVm drone = droneCatalog.get(droneId);
            Double maxPayload = drone != null && drone.maxPayload() != null
                    ? drone.maxPayload()
                    : fallbackMaxPayload.get(droneId);
            double effectiveCapWh = drone != null ? Math.max(1.0, MissionLegUtils.effectiveBatteryCapacityWh(drone)) : 0.0;
            double socPct = drone != null && drone.currentBatteryPct() != null
                    ? Math.max(0.0, Math.min(100.0, drone.currentBatteryPct()))
                    : 100.0;
            boolean capsChecked = false;
            boolean capsOk = true;

            int startLeg = chain.getFirst();
            int prevLeg = -1;
            for (int legPos : chain) {
                MissionLegUtils.PlannedLegSpec leg = legs.get(legPos);
                String pinned = explicit.get(leg.legIndex());
                if (pinned != null && !pinned.equals(droneId)) {
                    return new ChainConflict(d, startLeg, prevLeg, legPos);
                }
                if (prevLeg >= 0) {
                    if (maxPayload != null && maxPayload < leg.payloadWeightKg()) {
                        return new ChainConflict(d, startLeg, prevLeg, legPos);
                    }
                    if (drone != null && !normalizedReqCaps.isEmpty()) {
                        if (!capsChecked) {
                            Set<String> droneCaps = normalizeCapabilitySet(drone.capabilities());
                            capsOk = droneCaps.containsAll(normalizedReqCaps);
                            capsChecked = true;
                        }
                        if (!capsOk) {
                            return new ChainConflict(d, startLeg, prevLeg, legPos);
                        }
                    }
                }
                if (drone != null) {
                    double legWh = MissionLegUtils.estimateEnergyWh(
                            leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), drone, 1.0);
                    double usableWh = MissionLegUtils.usableBatteryWh(drone, socPct);
                    if (prevLeg >= 0 && usableWh < legWh) {
                        return new ChainConflict(d, startLeg, prevLeg, legPos);
                    }
                    if (leg.stopoverType() != null && leg.stopoverType().resetsBattery()) {
                        socPct = 100.0;
                    } else {
                        socPct = Math.max(0.0, socPct - (legWh / effectiveCapWh) * 100.0);
                    }
                }
                prevLeg = legPos;
            }
        }
        return null;
    }

    private void validateDroneAvailability(DroneBriefVm drone, String droneId, double requiredPayloadKg) {
        if (drone.status() != null && !"available".equalsIgnoreCase(drone.status())
                && !"idle".equalsIgnoreCase(drone.status())) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE, "registrationNumber",
                    drone.registrationNumber() != null ? drone.registrationNumber() : droneId);
        }
        if (drone.maxPayload() != null && drone.maxPayload() < requiredPayloadKg) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE,
                    "registrationNumber",
                    drone.registrationNumber() != null ? drone.registrationNumber() : droneId,
                    "reason",
                    String.format("Drone max payload (%.1f kg) is less than required payload (%.1f kg)",
                            drone.maxPayload(), requiredPayloadKg));
        }
    }

    private record LoadedHubs(Map<String, HubBriefVm> hubMap, List<HubBriefVm> activeHubs) {}

    private LoadedHubs loadMissionHubsAndActive(Mission mission, List<Waypoint> waypoints) {
        if (hubClientService == null) { return new LoadedHubs(new HashMap<>(), List.of()); }
        Set<String> hubIds = new HashSet<>();
        if (mission.getDepartureHubId() != null) { hubIds.add(mission.getDepartureHubId()); }
        if (mission.getArrivalHubId() != null) { hubIds.add(mission.getArrivalHubId()); }
        for (Waypoint wp : waypoints) {
            if (wp.getHubId() != null && !wp.getHubId().isBlank()) { hubIds.add(wp.getHubId().trim()); }
        }
        List<HubBriefVm> allHubs = hubClientService.getAllHubs();
        if (allHubs == null || allHubs.isEmpty()) { return new LoadedHubs(new HashMap<>(), List.of()); }
        Map<String, HubBriefVm> hubMap = new HashMap<>();
        List<HubBriefVm> activeHubs = new ArrayList<>();
        for (HubBriefVm hub : allHubs) {
            if (hub == null) { continue; }
            if (hub.id() != null && hubIds.contains(hub.id())) { hubMap.put(hub.id(), hub); }
            if (hub.isActive()) { activeHubs.add(hub); }
        }
        return new LoadedHubs(hubMap, activeHubs);
    }

    private static <T> CompletableFuture<T> supplyAsyncLimited(Semaphore limiter, Supplier<T> supplier) {
        SecurityContext ctx = SecurityContextHolder.getContext();
        return CompletableFuture.supplyAsync(() -> {
            limiter.acquireUninterruptibly();
            try {
                SecurityContextHolder.setContext(ctx);
                return supplier.get();
            } finally {
                SecurityContextHolder.clearContext();
                limiter.release();
            }
        }, VIRTUAL_EXECUTOR);
    }

    private static <T> T joinUnchecked(CompletableFuture<T> future) {
        try { return future.join(); } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException re) { throw re; }
            if (ex.getCause() instanceof Error err) { throw err; }
            throw ex;
        }
    }

    private Map<String, HubBriefVm> fetchRelevantHubs(Mission mission, List<Waypoint> waypoints) {
        if (hubClientService == null) {
            return new HashMap<>();
        }
        Set<String> hubIds = new HashSet<>();
        if (mission.getDepartureHubId() != null) {
            hubIds.add(mission.getDepartureHubId());
        }
        if (mission.getArrivalHubId() != null) {
            hubIds.add(mission.getArrivalHubId());
        }
        for (Waypoint wp : waypoints) {
            if (wp.getHubId() != null && !wp.getHubId().isBlank()) {
                hubIds.add(wp.getHubId().trim());
            }
        }
        return new HashMap<>(hubClientService.getHubsByIds(hubIds));
    }

    private MissionExecutionVm toExecutionVm(MissionExecution execution, List<MissionExecutionLeg> legs) {
        if (legs != null && !legs.isEmpty()) {
            List<MissionExecutionLegVm> legVms = missionExecutionMapper.toLegVmList(legs);
            MissionExecutionVm enriched = missionExecutionMapper.toVm(execution, legVms != null ? legVms : List.of());
            if (enriched != null) {
                return enriched;
            }
        }
        return missionExecutionMapper.toVm(execution);
    }

    private FlightCreateRequestVm createMissionProfileFlightRequest(
            Mission mission,
            String flightNumber,
            String droneId,
            String departureHubId,
            String arrivalHubId,
            String pilotId,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM,
            String notes,
            String executionId,
            List<com.utm.mission.viewmodel.client.FlightWaypointPayloadVm> waypoints,
            String missionId,
            Integer legIndex,
            Integer totalLegs,
            String dependsOnFlightId,
            Double payloadWeightKg,
            Double expectedInitialBatteryPct,
            Integer minimumTurnaroundMinutes,
            String arrivalStopoverType
    ) {
        FlightType flightType = mission != null && mission.getFlightType() != null
                ? mission.getFlightType()
                : FlightType.DELIVERY;
        OperationCategory operationCategory = mission != null && mission.getOperationCategory() != null
                ? mission.getOperationCategory()
                : OperationCategory.SPECIFIC;
        VisualLineOfSightMode vlosMode = mission != null && mission.getVlosMode() != null
                ? mission.getVlosMode()
                : VisualLineOfSightMode.BVLOS;
        LostC2LinkProcedure lostC2 = mission != null && mission.getLostC2LinkProcedure() != null
                ? mission.getLostC2LinkProcedure()
                : LostC2LinkProcedure.RETURN_TO_HOME;
        boolean specialOp = (mission != null && Boolean.TRUE.equals(mission.getSpecialOperation()))
                || flightType == FlightType.EMERGENCY;
        int rawPriority = mission != null && mission.getPriority() != null ? mission.getPriority() : 0;
        int priority = specialOp ? Math.max(100, rawPriority) : Math.max(0, Math.min(100, rawPriority));

        return new FlightCreateRequestVm(
                flightNumber,
                droneId,
                departureHubId,
                arrivalHubId,
                pilotId,
                scheduledDeparture,
                scheduledArrival,
                cruisingAltitudeM,
                notes,
                executionId,
                waypoints,
                missionId,
                legIndex,
                totalLegs,
                dependsOnFlightId,
                payloadWeightKg,
                expectedInitialBatteryPct,
                minimumTurnaroundMinutes,
                arrivalStopoverType,
                flightType.getValue(),
                operationCategory.getValue(),
                vlosMode.getValue(),
                lostC2.getValue(),
                priority,
                specialOp);
    }
}
