package com.utm.fleet.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.AccessDeniedException;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.fleet.mapper.FleetMapper;
import com.utm.fleet.model.FleetAssignment;
import com.utm.fleet.model.FleetConfiguration;
import com.utm.fleet.model.RebalancingTask;
import com.utm.fleet.model.enumeration.AssignedByType;
import com.utm.fleet.model.enumeration.AssignmentStatus;
import com.utm.fleet.model.enumeration.RebalancingStatus;
import com.utm.fleet.model.enumeration.RebalancingTrigger;
import com.utm.fleet.repository.FleetAssignmentRepository;
import com.utm.fleet.repository.FleetConfigurationRepository;
import com.utm.fleet.repository.RebalancingTaskRepository;
import com.utm.fleet.service.ScoringEngineService.MissionRequirements;
import com.utm.fleet.service.ScoringEngineService.ScoredDrone;
import com.utm.fleet.service.client.FleetInteropClientService;
import com.utm.fleet.viewmodel.assignment.AlternativeDroneVm;
import com.utm.fleet.viewmodel.assignment.AssignDronePostVm;
import com.utm.fleet.viewmodel.assignment.AssignmentResultVm;
import com.utm.fleet.viewmodel.assignment.FleetAssignmentVm;
import com.utm.fleet.viewmodel.assignment.RejectAssignmentPostVm;
import com.utm.fleet.viewmodel.client.DroneClientVm;
import com.utm.fleet.viewmodel.client.HubClientVm;
import com.utm.fleet.viewmodel.client.MissionClientVm;
import com.utm.fleet.viewmodel.config.FleetConfigPostVm;
import com.utm.fleet.viewmodel.config.FleetConfigPutVm;
import com.utm.fleet.viewmodel.config.FleetConfigurationVm;
import com.utm.fleet.viewmodel.config.FleetThresholdsVm;
import com.utm.fleet.viewmodel.config.ScoringWeightsVm;
import com.utm.fleet.viewmodel.overview.DroneAvailabilityVm;
import com.utm.fleet.viewmodel.overview.FleetOverviewVm;
import com.utm.fleet.viewmodel.overview.HubFleetStatusVm;
import com.utm.fleet.viewmodel.rebalancing.ApproveRebalancingPostVm;
import com.utm.fleet.viewmodel.rebalancing.CancelRebalancingPostVm;
import com.utm.fleet.viewmodel.rebalancing.CreateRebalancingPostVm;
import com.utm.fleet.viewmodel.rebalancing.RebalancingRecommendationVm;
import com.utm.fleet.viewmodel.rebalancing.RebalancingRuleVm;
import com.utm.fleet.viewmodel.rebalancing.RebalancingTaskVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
@Slf4j
public class FleetServiceImpl implements FleetService {

    private static final int MAX_CONCURRENT_TELEMETRY_LOOKUPS = 8;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private final FleetConfigurationRepository configRepository;
    private final FleetAssignmentRepository assignmentRepository;
    private final RebalancingTaskRepository rebalancingRepository;
    private final ScoringEngineService scoringEngine;
    private final FleetInteropClientService interopClient;
    private final FleetMapper fleetMapper;
    private final TransactionTemplate transactionTemplate;

    public FleetServiceImpl(
            FleetConfigurationRepository configRepository,
            FleetAssignmentRepository assignmentRepository,
            RebalancingTaskRepository rebalancingRepository,
            ScoringEngineService scoringEngine,
            FleetInteropClientService interopClient,
            FleetMapper fleetMapper) {
        this(configRepository, assignmentRepository, rebalancingRepository, scoringEngine, interopClient, fleetMapper, null);
    }

    @Autowired
    public FleetServiceImpl(
            FleetConfigurationRepository configRepository,
            FleetAssignmentRepository assignmentRepository,
            RebalancingTaskRepository rebalancingRepository,
            ScoringEngineService scoringEngine,
            FleetInteropClientService interopClient,
            FleetMapper fleetMapper,
            @Autowired(required = false) TransactionTemplate transactionTemplate) {
        this.configRepository = configRepository;
        this.assignmentRepository = assignmentRepository;
        this.rebalancingRepository = rebalancingRepository;
        this.scoringEngine = scoringEngine;
        this.interopClient = interopClient;
        this.fleetMapper = fleetMapper;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public FleetOverviewVm getFleetOverview() {
        CompletableFuture<List<DroneClientVm>> dronesFuture = supplyAsyncWithSecurityContext(() -> interopClient.getAllDrones(null));
        CompletableFuture<List<HubClientVm>> hubsFuture = supplyAsyncWithSecurityContext(interopClient::getAllHubs);
        CompletableFuture<List<MissionClientVm>> activeMissionsFuture = supplyAsyncWithSecurityContext(() -> interopClient.getMissionsByStatus("executing"));
        CompletableFuture<List<MissionClientVm>> scheduledMissionsFuture = supplyAsyncWithSecurityContext(() -> interopClient.getMissionsByStatus("scheduled"));
        List<DroneClientVm> drones = joinUnchecked(dronesFuture);
        List<HubClientVm> hubs = joinUnchecked(hubsFuture);
        List<MissionClientVm> activeMissions = joinUnchecked(activeMissionsFuture);
        List<MissionClientVm> scheduledMissions = joinUnchecked(scheduledMissionsFuture);

        int[] counts = countDroneStatuses(drones);
        Map<String, List<DroneClientVm>> byHub = groupDronesByHub(drones);
        List<HubFleetStatusVm> hubStatuses = hubs.stream()
                .filter(this::isActiveHub)
                .map(h -> buildHubFleetStatus(h, byHub.getOrDefault(h.id(), List.of())))
                .toList();

        double avgHours = calculateAverageFlightHours(drones);
        int health = calculateFleetHealth(drones);

        return new FleetOverviewVm(
                drones.size(),
                counts[0],
                counts[1],
                counts[2],
                counts[3],
                counts[4],
                activeMissions.size(),
                scheduledMissions.size(),
                hubStatuses,
                health,
                avgHours);
    }

    @Override
    public HubFleetStatusVm getHubStatus(String hubId) {
        HubClientVm hub = interopClient.getHubById(hubId)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId));
        List<DroneClientVm> drones = interopClient.getAllDrones(hubId);
        return buildHubFleetStatus(hub, drones);
    }

    @Override
    public List<DroneClientVm> getDronesAtHub(String hubId) {
        interopClient.getHubById(hubId)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId));
        return interopClient.getAllDrones(hubId);
    }

    @Override
    public List<DroneAvailabilityVm> getAvailableDrones(String hubId) {
        CompletableFuture<List<DroneClientVm>> dronesFuture = supplyAsyncWithSecurityContext(() -> interopClient.getAllDrones(hubId));
        CompletableFuture<List<MissionClientVm>> executingFuture = supplyAsyncWithSecurityContext(() -> interopClient.getMissionsByStatus("executing"));
        CompletableFuture<List<MissionClientVm>> scheduledFuture = supplyAsyncWithSecurityContext(() -> interopClient.getMissionsByStatus("scheduled"));
        return buildDroneAvailabilities(joinUnchecked(dronesFuture), joinUnchecked(executingFuture), joinUnchecked(scheduledFuture));
    }

    private List<DroneAvailabilityVm> buildDroneAvailabilities(List<DroneClientVm> drones, List<MissionClientVm> executing, List<MissionClientVm> scheduled) {

        Map<String, MissionClientVm> droneMissionMap = new HashMap<>();
        for (MissionClientVm m : executing) {
            if (m.droneId() != null) {
                droneMissionMap.putIfAbsent(m.droneId(), m);
            }
        }
        for (MissionClientVm m : scheduled) {
            if (m.droneId() != null) {
                droneMissionMap.putIfAbsent(m.droneId(), m);
            }
        }

        return drones.stream()
                .map(d -> {
                    MissionClientVm assigned = droneMissionMap.get(d.id());
                    return new DroneAvailabilityVm(
                            d,
                            d.status(),
                            d.currentHubId() != null ? d.currentHubId() : d.homeHubId(),
                            assigned != null ? assigned.id() : null,
                            estimateAvailableAt(assigned));
                })
                .toList();
    }

    @Override
    public AssignmentResultVm assignDrone(AssignDronePostVm postVm) {
        if (postVm == null || postVm.missionId() == null || postVm.missionId().isBlank()) {
            throw new BadRequestException(MessageCode.MISSION_NOT_FOUND, "Mission ID is required");
        }
        MissionClientVm mission = interopClient.getMissionById(postVm.missionId())
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", postVm.missionId()));

        CompletableFuture<HubClientVm> depHubFuture = supplyAsyncWithSecurityContext(() -> interopClient.getHubById(mission.departureHubId()).orElse(null));
        CompletableFuture<List<DroneClientVm>> dronesFuture = supplyAsyncWithSecurityContext(() -> interopClient.getAllDrones(null));
        CompletableFuture<List<MissionClientVm>> executingFuture = supplyAsyncWithSecurityContext(() -> interopClient.getMissionsByStatus("executing"));
        CompletableFuture<List<MissionClientVm>> scheduledFuture = supplyAsyncWithSecurityContext(() -> interopClient.getMissionsByStatus("scheduled"));
        CompletableFuture<List<HubClientVm>> allHubsFuture = supplyAsyncWithSecurityContext(interopClient::getAllHubs);
        CompletableFuture<Map<String, Double>> activeBatteriesFuture = supplyAsyncWithSecurityContext(interopClient::getActiveBatteryLevelsByDrone);

        ScoringWeightsVm weights = executeInTransaction(() -> {
            FleetConfiguration config = ensureActiveConfig();
            return config.getWeights() != null ? config.getWeights() : ScoringWeightsVm.balancedDefault();
        });

        HubClientVm depHub = joinUnchecked(depHubFuture);
        if (depHub == null) {
            String reason = "Departure hub not found";
            return new AssignmentResultVm(false, null, null, List.of(), reason,
                    new LocalizedMessageVm("FLEET_ASSIGN_DEP_HUB_NOT_FOUND", reason));
        }

        List<DroneClientVm> allDrones = joinUnchecked(dronesFuture);
        List<DroneAvailabilityVm> availabilities = buildDroneAvailabilities(
                allDrones, joinUnchecked(executingFuture), joinUnchecked(scheduledFuture));
        List<DroneClientVm> candidatePool = availabilities.stream()
                .filter(da -> da.currentMissionId() == null)
                .map(DroneAvailabilityVm::drone)
                .toList();

        if (candidatePool.isEmpty()) {
            String reason = "No unassigned drones available in fleet";
            return new AssignmentResultVm(false, null, null, List.of(), reason,
                    new LocalizedMessageVm("FLEET_ASSIGN_NO_UNASSIGNED_DRONES", reason));
        }

        Set<String> reservedDroneIds = new HashSet<>();
        for (RebalancingTask task : loadOpenRebalancingTasks()) {
            if (task.getDroneId() != null && !task.getDroneId().isBlank()) {
                reservedDroneIds.add(task.getDroneId());
            }
        }

        Map<String, HubClientVm> hubMap = joinUnchecked(allHubsFuture).stream()
                .collect(Collectors.toMap(HubClientVm::id, h -> h, (a, b) -> a));
        MissionRequirements req = new MissionRequirements(
                mission.departureHubId(),
                depHub.latitude(),
                depHub.longitude(),
                mission.estimatedDistance(),
                mission.estimatedDuration(),
                mission.payloadWeightKg(),
                mission.requiredCapabilities());

        Map<String, Double> hubDistances = scoringEngine.computeHubDistances(req, hubMap);
        Set<String> normalizedRequiredCaps = scoringEngine.normalizeCapabilities(req.requiredCapabilities());
        List<String> staticallyEligibleIds = candidatePool.stream()
                .filter(d -> scoringEngine.checkStaticIneligibility(
                        d, req, hubDistances, normalizedRequiredCaps, reservedDroneIds) == null)
                .map(DroneClientVm::id)
                .toList();

        Map<String, Double> activeBatteries = joinUnchecked(activeBatteriesFuture);
        Map<String, Optional<Double>> fetchedBatteries = new HashMap<>();
        prefetchBatteryLevels(staticallyEligibleIds, activeBatteries, fetchedBatteries);
        Map<String, Double> liveBatteries = new HashMap<>();
        for (String droneId : staticallyEligibleIds) {
            Double batchBattery = activeBatteries != null ? activeBatteries.get(droneId) : null;
            if (batchBattery != null) {
                liveBatteries.put(droneId, batchBattery);
            } else {
                fetchedBatteries.getOrDefault(droneId, Optional.empty()).ifPresent(b -> liveBatteries.put(droneId, b));
            }
        }

        double avgHours = calculateAverageFlightHours(allDrones);
        List<ScoredDrone> scored = scoringEngine.scoreDrones(
                candidatePool, req, weights, hubMap, liveBatteries, avgHours, reservedDroneIds);
        List<ScoredDrone> eligible = scored.stream().filter(ScoredDrone::eligible).toList();

        if (eligible.isEmpty()) {
            ScoredDrone top = scored.isEmpty() ? null : scored.get(0);
            String detail = top != null && top.ineligibilityReason() != null ? top.ineligibilityReason() : "";
            LocalizedMessageVm detailMsg = top != null ? top.ineligibilityMessage() : null;
            String reason = ("No eligible drones found. " + detail).trim();
            LocalizedMessageVm reasonMsg;
            if (detailMsg != null) {
                reasonMsg = new LocalizedMessageVm(
                        "FLEET_ASSIGN_NO_ELIGIBLE_DRONES_DETAIL",
                        Map.of(
                                "detailCode", detailMsg.code(),
                                "detailParams", detailMsg.params(),
                                "detail", detailMsg.defaultMessage()),
                        reason);
            } else if (!detail.isBlank()) {
                reasonMsg = new LocalizedMessageVm(
                        "FLEET_ASSIGN_NO_ELIGIBLE_DRONES_DETAIL",
                        Map.of("detail", detail),
                        reason);
            } else {
                reasonMsg = new LocalizedMessageVm("FLEET_ASSIGN_NO_ELIGIBLE_DRONES", reason);
            }
            return new AssignmentResultVm(false, null, null, scoringEngine.formatAlternatives(scored, 5), reason, reasonMsg);
        }

        ScoredDrone selected;
        boolean manualOverride = postVm.operatorOverride() != null && !postVm.operatorOverride().isBlank();
        if (manualOverride) {
            String overrideId = postVm.operatorOverride().trim();
            Optional<ScoredDrone> overrideMatch = eligible.stream()
                    .filter(sd -> overrideId.equals(sd.drone().id()))
                    .findFirst();
            if (overrideMatch.isEmpty()) {
                String reason = "Operator-selected drone is not eligible";
                return new AssignmentResultVm(
                        false,
                        null,
                        null,
                        scoringEngine.formatAlternatives(eligible, 5),
                        reason,
                        new LocalizedMessageVm("FLEET_ASSIGN_OVERRIDE_INELIGIBLE", reason));
            }
            selected = overrideMatch.get();
        } else {
            selected = eligible.get(0);
        }

        List<AlternativeDroneVm> alternatives = scoringEngine.formatAlternatives(
                eligible.stream().filter(sd -> !sd.drone().id().equals(selected.drone().id())).toList(),
                4);

        FleetAssignment assignment = fleetMapper.toAssignmentEntity(
                mission.id(),
                selected.drone().id(),
                selected.scores(),
                weights,
                selected.finalScore(),
                manualOverride ? AssignedByType.OPERATOR : AssignedByType.SYSTEM,
                manualOverride ? resolveActorId(null) : null,
                alternatives);

        FleetAssignment saved = executeInTransaction(() -> assignmentRepository.save(assignment));
        return new AssignmentResultVm(true, fleetMapper.toAssignmentVm(saved), selected.drone(), alternatives, null);
    }

    @Override
    public FleetAssignmentVm acceptAssignment(String id) {
        FleetAssignment saved = executeInTransaction(() -> {
            FleetAssignment assignment = assignmentRepository.findById(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.FLEET_ASSIGNMENT_NOT_FOUND, "id", id));
            if (assignment.getStatus() != AssignmentStatus.PENDING) {
                throw new BadRequestException(MessageCode.FLEET_ASSIGNMENT_INVALID_STATE,
                        "Only pending assignments can be accepted");
            }
            assignment.setStatus(AssignmentStatus.ACCEPTED);
            assignment.setOperatorId(resolveActorId(assignment.getOperatorId()));
            return assignmentRepository.save(assignment);
        });

        if (saved.getDroneId() != null) {
            interopClient.updateDroneStatus(saved.getDroneId(), "standby");
            interopClient.updateMissionDrone(saved.getMissionId(), saved.getDroneId());
        }
        return fleetMapper.toAssignmentVm(saved);
    }

    @Override
    public FleetAssignmentVm rejectAssignment(String id, RejectAssignmentPostVm postVm) {
        FleetAssignment saved = executeInTransaction(() -> {
            FleetAssignment assignment = assignmentRepository.findById(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.FLEET_ASSIGNMENT_NOT_FOUND, "id", id));
            if (assignment.getStatus() != AssignmentStatus.PENDING) {
                throw new BadRequestException(MessageCode.FLEET_ASSIGNMENT_INVALID_STATE,
                        "Only pending assignments can be rejected");
            }
            assignment.setStatus(AssignmentStatus.REJECTED);
            assignment.setRejectionReason(postVm != null && postVm.reason() != null
                    ? postVm.reason().trim()
                    : "Rejected by operator");
            assignment.setOperatorId(resolveActorId(assignment.getOperatorId()));
            return assignmentRepository.save(assignment);
        });

        if (postVm != null && postVm.alternativeDroneId() != null && !postVm.alternativeDroneId().isBlank()) {
            AssignmentResultVm reassigned = assignDrone(new AssignDronePostVm(
                    saved.getMissionId(),
                    postVm.alternativeDroneId().trim()));
            if (reassigned.success() && reassigned.assignment() != null) {
                return reassigned.assignment();
            }
        }
        return fleetMapper.toAssignmentVm(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<FleetAssignmentVm> getAssignmentHistory(String missionId) {
        return fleetMapper.toAssignmentVmList(assignmentRepository.findByMissionIdOrderByCreatedOnDesc(missionId));
    }

    @Override
    public List<RebalancingRecommendationVm> analyzeRebalancingNeeds() {
        FleetThresholdsVm thresholds = executeInTransaction(() -> {
            FleetConfiguration config = ensureActiveConfig();
            return config.getThresholds() != null
                    ? config.getThresholds()
                    : FleetThresholdsVm.balancedDefault();
        });

        if (thresholds.quietHoursOnly() && !isWithinQuietHours(thresholds)) {
            return List.of();
        }

        long activeRepositions = rebalancingRepository.countByStatus(RebalancingStatus.IN_PROGRESS);
        int remainingSlots = (int) Math.max(0L, thresholds.maxConcurrentRepositions() - activeRepositions);
        if (remainingSlots <= 0) {
            return List.of();
        }

        List<RebalancingTask> openTasks = loadOpenRebalancingTasks();
        Set<String> reservedDroneIds = new HashSet<>();
        Map<String, Integer> inboundByHub = new HashMap<>();
        for (RebalancingTask task : openTasks) {
            if (task.getDroneId() != null && !task.getDroneId().isBlank()) {
                reservedDroneIds.add(task.getDroneId());
            }
            if (task.getTargetHubId() != null && !task.getTargetHubId().isBlank()) {
                inboundByHub.merge(task.getTargetHubId(), 1, Integer::sum);
            }
        }

        Set<String> cooldownHubIds = new HashSet<>();
        if (thresholds.rebalanceCooldownMinutes() > 0) {
            ZonedDateTime cooldownCutoff = ZonedDateTime.now().minusMinutes(thresholds.rebalanceCooldownMinutes());
            List<RebalancingTask> recentCompleted = rebalancingRepository.findByStatusAndCompletedAtAfter(
                    RebalancingStatus.COMPLETED, cooldownCutoff);
            if (recentCompleted != null) {
                for (RebalancingTask task : recentCompleted) {
                    if (task.getSourceHubId() != null) {
                        cooldownHubIds.add(task.getSourceHubId());
                    }
                    if (task.getTargetHubId() != null) {
                        cooldownHubIds.add(task.getTargetHubId());
                    }
                }
            }
        }

        CompletableFuture<List<DroneClientVm>> allDronesFuture = supplyAsyncWithSecurityContext(() -> interopClient.getAllDrones(null));
        CompletableFuture<List<HubClientVm>> allHubsFuture = supplyAsyncWithSecurityContext(interopClient::getAllHubs);
        CompletableFuture<Map<String, Double>> activeBatteriesFuture = supplyAsyncWithSecurityContext(interopClient::getActiveBatteryLevelsByDrone);
        List<DroneClientVm> allDrones = joinUnchecked(allDronesFuture);
        List<HubClientVm> allHubs = joinUnchecked(allHubsFuture);
        Map<String, List<DroneClientVm>> dronesByHub = groupDronesByHub(allDrones);

        List<NeedyHubDemand> needyDemands = new ArrayList<>();
        List<DonorHubSupply> donorSupplies = new ArrayList<>();
        for (HubClientVm hub : allHubs) {
            if (!isActiveHub(hub) || hub.id() == null || cooldownHubIds.contains(hub.id())) {
                continue;
            }
            List<DroneClientVm> hubDrones = dronesByHub.getOrDefault(hub.id(), List.of());
            HubFleetStatusVm hs = buildHubFleetStatus(hub, hubDrones);

            int inbound = inboundByHub.getOrDefault(hub.id(), 0);
            int effectiveAvailable = hs.availableDrones() + inbound;
            int rawDeficit = thresholds.minDronesPerHub() - effectiveAvailable;
            int maxCapacity = hub.maxDroneCapacity() != null && hub.maxDroneCapacity() > 0
                    ? hub.maxDroneCapacity()
                    : Integer.MAX_VALUE;
            int freeCapacity = Math.max(0, maxCapacity - (hs.totalDrones() + inbound));
            int netDeficit = Math.min(Math.max(0, rawDeficit), freeCapacity);
            if (netDeficit > 0) {
                needyDemands.add(new NeedyHubDemand(hub, hs, effectiveAvailable, netDeficit));
            }

            List<DroneClientVm> unreservedSorted = hubDrones.stream()
                    .filter(d -> isAvailableStatus(d.status()) && !reservedDroneIds.contains(d.id()))
                    .sorted(Comparator
                            .comparingDouble((DroneClientVm d) -> d.totalFlightHours() != null ? d.totalFlightHours() : 0.0)
                            .thenComparing(d -> d.id() != null ? d.id() : ""))
                    .toList();
            int surplus = unreservedSorted.size() - thresholds.minDonorReserve();
            if (surplus > 0) {
                donorSupplies.add(new DonorHubSupply(hub, hs, unreservedSorted, surplus));
            }
        }

        if (needyDemands.isEmpty() || donorSupplies.isEmpty()) {
            return List.of();
        }

        int numDonors = donorSupplies.size();
        int numNeedy = needyDemands.size();
        double[][] distMatrix = new double[numDonors][numNeedy];
        for (int i = 0; i < numDonors; i++) {
            HubClientVm donorHub = donorSupplies.get(i).hub();
            for (int j = 0; j < numNeedy; j++) {
                HubClientVm needyHub = needyDemands.get(j).hub();
                if (donorHub.id().equals(needyHub.id())) {
                    distMatrix[i][j] = Double.POSITIVE_INFINITY;
                } else if (donorHub.latitude() != null && donorHub.longitude() != null
                        && needyHub.latitude() != null && needyHub.longitude() != null) {
                    distMatrix[i][j] = scoringEngine.haversineMeters(
                            donorHub.latitude(), donorHub.longitude(),
                            needyHub.latitude(), needyHub.longitude());
                } else {
                    distMatrix[i][j] = 0.0;
                }
            }
        }

        List<List<CandidateDonorDrone>> candidatesByDonor = new ArrayList<>(numDonors);
        List<String> wave1Ids = new ArrayList<>();
        int totalRangeFeasible = 0;
        for (int i = 0; i < numDonors; i++) {
            DonorHubSupply donor = donorSupplies.get(i);
            int donorCap = Math.min(donor.surplus(), remainingSlots);
            List<CandidateDonorDrone> donorCandidates = new ArrayList<>();
            for (DroneClientVm drone : donor.unreservedAvailable()) {
                double maxUsableRange = (drone.maxRangeM() != null && drone.maxRangeM() > 0
                        ? drone.maxRangeM()
                        : 50000.0) * (1.0 - ScoringEngineService.RESERVE_FRACTION);
                boolean canReachAny = false;
                for (int j = 0; j < numNeedy; j++) {
                    if (distMatrix[i][j] <= maxUsableRange) {
                        canReachAny = true;
                        break;
                    }
                }
                if (canReachAny) {
                    donorCandidates.add(new CandidateDonorDrone(i, drone, maxUsableRange));
                    if (donorCandidates.size() <= donorCap && drone.id() != null) {
                        wave1Ids.add(drone.id());
                    }
                }
            }
            candidatesByDonor.add(donorCandidates);
            totalRangeFeasible += donorCandidates.size();
        }
        if (totalRangeFeasible == 0) {
            return List.of();
        }

        Map<String, Double> activeBatteries = joinUnchecked(activeBatteriesFuture);
        Map<String, Optional<Double>> batteryLookupCache = new HashMap<>();
        prefetchBatteryLevels(wave1Ids, activeBatteries, batteryLookupCache);

        // Fetch remaining higher-hour drones only when wave-1 drones cannot saturate a reachable needy hub.
        List<CandidateDonorDrone> candidateDrones = new ArrayList<>();
        List<String> wave2Ids = new ArrayList<>();
        List<CandidateDonorDrone> wave2Candidates = new ArrayList<>();
        for (int i = 0; i < numDonors; i++) {
            List<CandidateDonorDrone> donorCandidates = candidatesByDonor.get(i);
            int donorCap = Math.min(donorSupplies.get(i).surplus(), remainingSlots);
            int wave1Count = Math.min(donorCap, donorCandidates.size());
            int[] readyPerNeedy = new int[numNeedy];
            for (int k = 0; k < wave1Count; k++) {
                CandidateDonorDrone cand = donorCandidates.get(k);
                candidateDrones.add(cand);
                double effBatt = resolveEffectiveRebalanceBattery(cand.drone().id(), activeBatteries, batteryLookupCache);
                for (int j = 0; j < numNeedy; j++) {
                    double distM = distMatrix[i][j];
                    if (distM <= cand.maxUsableRangeM()
                            && effBatt >= Math.max(thresholds.minBatteryForReposition(),
                                    scoringEngine.estimateFerryBatteryPct(cand.drone(), distM))) {
                        readyPerNeedy[j]++;
                    }
                }
            }
            if (wave1Count < donorCandidates.size()) {
                for (int k = wave1Count; k < donorCandidates.size(); k++) {
                    CandidateDonorDrone cand = donorCandidates.get(k);
                    boolean needed = false;
                    for (int j = 0; j < numNeedy; j++) {
                        int capToNeedy = Math.min(donorCap, needyDemands.get(j).netDeficit());
                        if (distMatrix[i][j] <= cand.maxUsableRangeM() && readyPerNeedy[j] < capToNeedy) {
                            needed = true;
                            break;
                        }
                    }
                    if (needed) {
                        wave2Candidates.add(cand);
                        if (cand.drone().id() != null) {
                            wave2Ids.add(cand.drone().id());
                        }
                    }
                }
            }
        }
        if (!wave2Ids.isEmpty()) {
            prefetchBatteryLevels(wave2Ids, activeBatteries, batteryLookupCache);
        }
        candidateDrones.addAll(wave2Candidates);

        int numCandidates = candidateDrones.size();
        int source = 0;
        int donorOffset = 1;
        int droneOffset = donorOffset + numDonors;
        int needyOffset = droneOffset + numCandidates;
        int sink = needyOffset + numNeedy;

        MinCostMaxFlow mcmf = new MinCostMaxFlow(sink + 1);
        for (int i = 0; i < numDonors; i++) {
            mcmf.addEdge(source, donorOffset + i, donorSupplies.get(i).surplus(), 0L);
        }

        List<AssignedFlowArc> candidateArcs = new ArrayList<>();
        for (int dIdx = 0; dIdx < numCandidates; dIdx++) {
            CandidateDonorDrone cand = candidateDrones.get(dIdx);
            DroneClientVm drone = cand.drone();
            double effectiveBattery = resolveEffectiveRebalanceBattery(drone.id(), activeBatteries, batteryLookupCache);
            long wearCost = Math.max(0L, Math.round((drone.totalFlightHours() != null ? drone.totalFlightHours() : 0.0) * 10.0));
            boolean hasFeasibleEdge = false;
            int droneNode = droneOffset + dIdx;

            for (int j = 0; j < numNeedy; j++) {
                double distM = distMatrix[cand.donorIndex()][j];
                if (distM > cand.maxUsableRangeM()) {
                    continue;
                }
                double requiredBattery = Math.max(
                        thresholds.minBatteryForReposition(),
                        scoringEngine.estimateFerryBatteryPct(drone, distM));
                if (effectiveBattery < requiredBattery) {
                    continue;
                }
                hasFeasibleEdge = true;
                long distCost = Math.max(0L, Math.round(distM));
                MinCostMaxFlow.Edge arc = mcmf.addEdge(droneNode, needyOffset + j, 1, distCost);
                candidateArcs.add(new AssignedFlowArc(cand.donorIndex(), j, drone, distM, arc));
            }
            if (hasFeasibleEdge) {
                mcmf.addEdge(donorOffset + cand.donorIndex(), droneNode, 1, wearCost);
            }
        }

        // Shift sink slot costs non-negative so Johnson potentials start at 0 while
        // strictly prioritizing 0-drone starved hubs over 1-drone and 2+-drone hubs.
        for (int j = 0; j < numNeedy; j++) {
            NeedyHubDemand needy = needyDemands.get(j);
            for (int slot = 0; slot < needy.netDeficit(); slot++) {
                int countBefore = needy.effectiveAvailable() + slot;
                long slotCost = countBefore == 0 ? 0L : (countBefore == 1 ? 900_000_000L : 1_000_000_000L);
                mcmf.addEdge(needyOffset + j, sink, 1, slotCost);
            }
        }

        mcmf.sendFlow(source, sink, remainingSlots);

        List<MatchedRecommendation> matched = new ArrayList<>();
        for (AssignedFlowArc flowArc : candidateArcs) {
            if (flowArc.edge().flow <= 0) {
                continue;
            }
            HubFleetStatusVm donor = donorSupplies.get(flowArc.donorIndex()).status();
            HubFleetStatusVm needy = needyDemands.get(flowArc.needyIndex()).status();
            int priority = (needy.availableDrones() == 0 ? 100 : (needy.availableDrones() == 1 ? 50 : 25))
                    + (donor.availableDrones() > 5 ? 10 : 0);
            String reason = String.format("Hub %s has %d available drones (minimum: %d)",
                    needy.hubName(), needy.availableDrones(), thresholds.minDronesPerHub());
            LocalizedMessageVm reasonMsg = new LocalizedMessageVm(
                    "FLEET_REBALANCE_LOW_DRONES",
                    Map.of(
                            "hubName", needy.hubName() != null ? needy.hubName() : "",
                            "availableDrones", needy.availableDrones(),
                            "minDrones", thresholds.minDronesPerHub()),
                    reason);
            RebalancingRecommendationVm rec = new RebalancingRecommendationVm(
                    donor,
                    needy,
                    flowArc.drone(),
                    RebalancingTrigger.THRESHOLD_BREACH.getValue(),
                    priority,
                    reason,
                    reasonMsg);
            matched.add(new MatchedRecommendation(rec, flowArc.distanceMeters()));
        }

        matched.sort(Comparator
                .comparingInt((MatchedRecommendation m) -> m.recommendation().priority()).reversed()
                .thenComparingDouble(MatchedRecommendation::distanceMeters));
        return matched.stream().map(MatchedRecommendation::recommendation).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RebalancingTaskVm> getPendingRebalancingTasks() {
        return fleetMapper.toRebalancingVmList(
                rebalancingRepository.findByStatusOrderByPriorityDescCreatedOnAsc(RebalancingStatus.PENDING));
    }

    @Override
    @Transactional(readOnly = true)
    public List<RebalancingTaskVm> getActiveRebalancingTasks() {
        return fleetMapper.toRebalancingVmList(
                rebalancingRepository.findByStatusInOrderByPriorityDescCreatedOnAsc(
                        List.of(RebalancingStatus.APPROVED, RebalancingStatus.IN_PROGRESS)));
    }

    @Override
    @Transactional(readOnly = true)
    public List<RebalancingTaskVm> getRebalancingHistory(int limit, int offset) {
        int safeLimit = Math.min(Math.max(limit > 0 ? limit : 20, 1), 200);
        int page = Math.max(0, offset) / safeLimit;
        return fleetMapper.toRebalancingVmList(
                rebalancingRepository.findAllByOrderByCreatedOnDesc(PageRequest.of(page, safeLimit)));
    }

    @Override
    public RebalancingTaskVm createRebalancingTask(CreateRebalancingPostVm postVm) {
        if (postVm == null || postVm.sourceHubId() == null || postVm.sourceHubId().isBlank()
                || postVm.targetHubId() == null || postVm.targetHubId().isBlank()
                || postVm.droneId() == null || postVm.droneId().isBlank()) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Source hub, target hub, and drone ID are required");
        }
        if (postVm.sourceHubId().trim().equals(postVm.targetHubId().trim())) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Source and target hubs must be different");
        }

        HubClientVm sourceHub = interopClient.getHubById(postVm.sourceHubId())
                .orElseThrow(() -> new NotFoundException(MessageCode.DEPARTURE_HUB_NOT_FOUND, "id", postVm.sourceHubId()));
        HubClientVm targetHub = interopClient.getHubById(postVm.targetHubId())
                .orElseThrow(() -> new NotFoundException(MessageCode.ARRIVAL_HUB_NOT_FOUND, "id", postVm.targetHubId()));
        if (sourceHub.id().equals(targetHub.id())) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Source and target hubs must be different");
        }
        DroneClientVm drone = interopClient.getDroneById(postVm.droneId())
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", postVm.droneId()));

        int targetAvailable = (int) interopClient.getAllDrones(targetHub.id()).stream()
                .filter(d -> isAvailableStatus(d.status()))
                .count();
        boolean autoApprove = Boolean.TRUE.equals(postVm.autoApprove());

        RebalancingTask saved = executeInTransaction(() -> {
            FleetConfiguration config = ensureActiveConfig();
            int minDrones = config.getThresholds() != null ? config.getThresholds().minDronesPerHub() : 2;
            RebalancingRuleVm rule = new RebalancingRuleVm(
                    "manual",
                    "Manual rebalancing transfer from " + sourceHub.name() + " to " + targetHub.name(),
                    minDrones,
                    targetAvailable);
            RebalancingTask task = fleetMapper.toRebalancingEntity(
                    sourceHub.id(),
                    targetHub.id(),
                    drone.id(),
                    RebalancingTrigger.MANUAL,
                    rule,
                    50,
                    autoApprove ? RebalancingStatus.APPROVED : RebalancingStatus.PENDING,
                    autoApprove ? ZonedDateTime.now() : null,
                    autoApprove ? resolveActorId("system") : null);
            return rebalancingRepository.save(task);
        });
        return fleetMapper.toRebalancingVm(saved);
    }

    @Override
    @Transactional
    public RebalancingTaskVm approveRebalancingTask(String id, ApproveRebalancingPostVm postVm) {
        RebalancingTask task = rebalancingRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
        if (task.getStatus() != RebalancingStatus.PENDING) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Cannot approve rebalancing task in " + task.getStatus() + " status");
        }
        task.setStatus(RebalancingStatus.APPROVED);
        task.setApprovedBy(resolveActorId(postVm != null ? postVm.operatorId() : null));
        task.setApprovedAt(ZonedDateTime.now());
        return fleetMapper.toRebalancingVm(rebalancingRepository.save(task));
    }

    @Override
    public RebalancingTaskVm executeRebalancingTask(String id) {
        ZonedDateTime startedAt = ZonedDateTime.now();
        RebalancingTask snapshot = executeInTransaction(() -> {
            RebalancingTask task = rebalancingRepository.findById(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
            if (task.getStatus() != RebalancingStatus.APPROVED) {
                throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                        "Only approved rebalancing tasks can be executed");
            }
            int updated = rebalancingRepository.transitionStatus(
                    id, RebalancingStatus.APPROVED, RebalancingStatus.IN_PROGRESS, startedAt);
            if (updated == 0) {
                throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                        "Only approved rebalancing tasks can be executed");
            }
            return task;
        });

        Optional<String> missionId;
        Optional<String> flightId;
        try {
            HubClientVm sourceHub = interopClient.getHubById(snapshot.getSourceHubId())
                    .orElseThrow(() -> new NotFoundException(MessageCode.DEPARTURE_HUB_NOT_FOUND, "id", snapshot.getSourceHubId()));
            HubClientVm targetHub = interopClient.getHubById(snapshot.getTargetHubId())
                    .orElseThrow(() -> new NotFoundException(MessageCode.ARRIVAL_HUB_NOT_FOUND, "id", snapshot.getTargetHubId()));

            missionId = interopClient.createRepositioningMission(snapshot.getDroneId(), sourceHub, targetHub);
            flightId = interopClient.createRepositioningFlight(
                    missionId.orElse(null), snapshot.getDroneId(), sourceHub, targetHub);
            if (missionId.isEmpty() && flightId.isEmpty()) {
                throw new BadRequestException(MessageCode.FLIGHT_CREATION_FAILED,
                        "Failed to create repositioning mission or flight");
            }
        } catch (RuntimeException ex) {
            executeInTransaction(() -> rebalancingRepository.transitionStatus(
                    id, RebalancingStatus.IN_PROGRESS, RebalancingStatus.APPROVED, null));
            throw ex;
        }

        RebalancingTask saved = executeInTransaction(() -> {
            RebalancingTask task = rebalancingRepository.findById(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
            task.setRepositioningMissionId(missionId.orElse(null));
            task.setRepositioningFlightId(flightId.orElse(null));
            task.setStatus(RebalancingStatus.IN_PROGRESS);
            task.setStartedAt(startedAt);
            return rebalancingRepository.save(task);
        });

        interopClient.updateDroneStatus(saved.getDroneId(), "standby");
        return fleetMapper.toRebalancingVm(saved);
    }

    @Override
    @Transactional
    public RebalancingTaskVm cancelRebalancingTask(String id, CancelRebalancingPostVm postVm) {
        RebalancingTask task = rebalancingRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
        if (task.getStatus() == RebalancingStatus.COMPLETED
                || task.getStatus() == RebalancingStatus.CANCELLED
                || task.getStatus() == RebalancingStatus.FAILED) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Cannot cancel rebalancing task in " + task.getStatus() + " status");
        }
        task.setStatus(RebalancingStatus.CANCELLED);
        task.setCancelledReason(postVm != null && postVm.reason() != null && !postVm.reason().isBlank()
                ? postVm.reason().trim()
                : "Cancelled by operator");
        return fleetMapper.toRebalancingVm(rebalancingRepository.save(task));
    }

    @Override
    public RebalancingTaskVm completeRebalancingTask(String id) {
        RebalancingTask saved = executeInTransaction(() -> {
            RebalancingTask task = rebalancingRepository.findById(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
            if (task.getStatus() == RebalancingStatus.CANCELLED
                    || task.getStatus() == RebalancingStatus.FAILED
                    || task.getStatus() == RebalancingStatus.COMPLETED
                    || task.getStatus() == RebalancingStatus.PENDING) {
                throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                        "Cannot complete rebalancing task in " + task.getStatus() + " status");
            }
            task.setStatus(RebalancingStatus.COMPLETED);
            task.setCompletedAt(ZonedDateTime.now());
            return rebalancingRepository.save(task);
        });
        interopClient.updateDroneHub(saved.getDroneId(), saved.getTargetHubId());
        interopClient.updateDroneStatus(saved.getDroneId(), "available");
        return fleetMapper.toRebalancingVm(saved);
    }

    @Override
    @Transactional
    public FleetConfigurationVm getActiveConfig() {
        return fleetMapper.toConfigVm(ensureActiveConfig());
    }

    @Override
    @Transactional(readOnly = true)
    public List<FleetConfigurationVm> getAllConfigs() {
        return fleetMapper.toConfigVmList(configRepository.findAllByOrderByIsActiveDescIsPresetDescNameAsc());
    }

    @Override
    @Transactional(readOnly = true)
    public FleetConfigurationVm getConfigById(String id) {
        FleetConfiguration config = configRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLEET_CONFIG_NOT_FOUND, "id", id));
        return fleetMapper.toConfigVm(config);
    }

    @Override
    @Transactional
    public FleetConfigurationVm createConfig(FleetConfigPostVm postVm) {
        if (postVm == null || postVm.name() == null || postVm.name().isBlank()) {
            throw new BadRequestException(MessageCode.FLEET_CONFIG_NAME_REQUIRED);
        }
        String name = postVm.name().trim();
        if (configRepository.existsByNameIgnoreCase(name)) {
            throw new DuplicatedException(MessageCode.FLEET_CONFIG_NAME_ALREADY_EXISTED, "name", name);
        }
        if (postVm.weights() != null) {
            validateWeights(postVm.weights());
        }

        FleetConfiguration config = fleetMapper.toConfigEntity(postVm, name);
        return fleetMapper.toConfigVm(configRepository.save(config));
    }

    @Override
    @Transactional
    public FleetConfigurationVm updateConfig(String id, FleetConfigPutVm putVm) {
        FleetConfiguration config = configRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLEET_CONFIG_NOT_FOUND, "id", id));
        if (Boolean.TRUE.equals(config.getIsPreset())) {
            throw new AccessDeniedException(MessageCode.FLEET_PRESET_IMMUTABLE);
        }
        if (putVm != null && putVm.weights() != null) {
            validateWeights(putVm.weights());
        }

        if (putVm != null && putVm.name() != null && !putVm.name().isBlank()
                && !putVm.name().trim().equalsIgnoreCase(config.getName())) {
            if (configRepository.existsByNameIgnoreCase(putVm.name().trim())) {
                throw new DuplicatedException(MessageCode.FLEET_CONFIG_NAME_ALREADY_EXISTED, "name", putVm.name().trim());
            }
            config.setName(putVm.name().trim());
        }
        if (putVm != null) {
            fleetMapper.updateConfigEntity(putVm, config);
        }
        return fleetMapper.toConfigVm(configRepository.save(config));
    }

    @Override
    @Transactional
    public FleetConfigurationVm activateConfig(String id) {
        FleetConfiguration config = configRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLEET_CONFIG_NOT_FOUND, "id", id));
        configRepository.deactivateAll();
        config.setIsActive(true);
        return fleetMapper.toConfigVm(configRepository.save(config));
    }

    @Override
    public void handleFlightLifecycleEvent(FlightLifecycleEvent event) {
        if (event == null || event.eventType() == null) {
            return;
        }
        if (FlightLifecycleEvent.FLIGHT_COMPLETED.equals(event.eventType())) {
            Optional<RebalancingTask> matching = Optional.empty();
            if (event.flightId() != null) {
                matching = rebalancingRepository.findFirstByRepositioningFlightIdAndStatus(
                        event.flightId(), RebalancingStatus.IN_PROGRESS);
            }
            if (matching.isEmpty() && event.droneId() != null) {
                matching = rebalancingRepository.findFirstByDroneIdAndStatusOrderByCreatedOnDesc(
                                event.droneId(), RebalancingStatus.IN_PROGRESS)
                        .filter(task -> task.getRepositioningFlightId() == null
                                || task.getRepositioningFlightId().isBlank()
                                || Objects.equals(task.getRepositioningFlightId(), event.flightId()));
            }
            matching.ifPresent(task -> {
                log.info("Auto-completing rebalancing task {} upon flight {} completion", task.getId(), event.flightId());
                completeRebalancingTask(task.getId());
            });
        } else if (FlightLifecycleEvent.FLIGHT_CANCELLED.equals(event.eventType())
                || FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING.equals(event.eventType())) {
            if (event.flightId() != null) {
                Optional<RebalancingTask> failed = executeInTransaction(() -> {
                    Optional<RebalancingTask> opt = rebalancingRepository.findFirstByRepositioningFlightIdAndStatus(
                            event.flightId(), RebalancingStatus.IN_PROGRESS);
                    opt.ifPresent(task -> {
                        task.setStatus(RebalancingStatus.FAILED);
                        task.setFailureReason("Repositioning flight terminated with event: " + event.eventType());
                        rebalancingRepository.save(task);
                    });
                    return opt;
                });
                failed.ifPresent(task -> interopClient.updateDroneStatus(task.getDroneId(), "available"));
            }
        }
    }

    private void validateWeights(ScoringWeightsVm w) {
        double[] values = { w.proximity(), w.battery(), w.capability(), w.utilization(), w.maintenance() };
        double sum = 0.0;
        for (double v : values) {
            if (!Double.isFinite(v) || v < 0.0) {
                throw new BadRequestException("Scoring weights must be finite and non-negative");
            }
            sum += v;
        }
        if (Math.abs(sum - 1.0) > 0.01) {
            throw new BadRequestException("Scoring weights must sum to 1.0");
        }
    }

    private <T> T executeInTransaction(Supplier<T> work) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> work.get());
        }
        return work.get();
    }

    private FleetConfiguration ensureActiveConfig() {
        return configRepository.findFirstByIsActiveTrue().orElseGet(() -> {
            FleetConfiguration fallback = new FleetConfiguration();
            fallback.setName("Balanced Mode");
            fallback.setDescription("Balance efficiency with fleet health and capability matching");
            fallback.setWeights(ScoringWeightsVm.balancedDefault());
            fallback.setThresholds(FleetThresholdsVm.balancedDefault());
            fallback.setIsPreset(true);
            fallback.setIsActive(true);
            return configRepository.save(fallback);
        });
    }

    private HubFleetStatusVm buildHubFleetStatus(HubClientVm hub, List<DroneClientVm> drones) {
        int[] counts = countDroneStatuses(drones);
        int cap = hub.maxDroneCapacity() != null && hub.maxDroneCapacity() > 0 ? hub.maxDroneCapacity() : 0;
        double util = cap > 0 ? Math.round(((double) drones.size() / cap) * 10000.0) / 100.0 : 0.0;
        List<String> ids = drones.stream().map(DroneClientVm::id).toList();
        return new HubFleetStatusVm(
                hub.id(),
                hub.name(),
                drones.size(),
                counts[0],
                counts[1],
                counts[2],
                counts[3],
                ids,
                util,
                ZonedDateTime.now());
    }

    private int[] countDroneStatuses(List<DroneClientVm> drones) {
        int available = 0;
        int busy = 0;
        int charging = 0;
        int maintenance = 0;
        int offline = 0;
        for (DroneClientVm d : drones) {
            String s = d.status() != null ? d.status().toLowerCase(Locale.ROOT) : "";
            switch (s) {
                case "available" -> available++;
                case "in_flight", "flying", "executing", "busy", "standby" -> busy++;
                case "charging" -> charging++;
                case "maintenance" -> maintenance++;
                default -> offline++;
            }
        }
        return new int[] { available, busy, charging, maintenance, offline };
    }

    private Map<String, List<DroneClientVm>> groupDronesByHub(List<DroneClientVm> drones) {
        Map<String, List<DroneClientVm>> grouped = new HashMap<>();
        for (DroneClientVm d : drones) {
            String hubId = d.currentHubId() != null && !d.currentHubId().isBlank() ? d.currentHubId() : d.homeHubId();
            if (hubId != null && !hubId.isBlank()) {
                grouped.computeIfAbsent(hubId, k -> new ArrayList<>()).add(d);
            }
        }
        return grouped;
    }

    private boolean isAvailableStatus(String status) {
        return status != null && "available".equalsIgnoreCase(status.trim());
    }

    private boolean isActiveHub(HubClientVm hub) {
        return hub != null && (hub.status() == null || !"inactive".equalsIgnoreCase(hub.status().trim()));
    }

    private double calculateAverageFlightHours(List<DroneClientVm> drones) {
        if (drones == null || drones.isEmpty()) {
            return 0.0;
        }
        double total = drones.stream()
                .mapToDouble(d -> d.totalFlightHours() != null ? d.totalFlightHours() : 0.0)
                .sum();
        return Math.round((total / drones.size()) * 100.0) / 100.0;
    }

    private int calculateFleetHealth(List<DroneClientVm> drones) {
        if (drones == null || drones.isEmpty()) {
            return 100;
        }
        double sum = 0.0;
        ZonedDateTime now = ZonedDateTime.now();
        for (DroneClientVm d : drones) {
            double score = d.batteryHealthPct() != null ? d.batteryHealthPct() : 100.0;
            if (d.status() != null && "maintenance".equalsIgnoreCase(d.status())) {
                score -= 50.0;
            }
            if (d.nextMaintenance() != null && d.nextMaintenance().isBefore(now)) {
                score -= 30.0;
            }
            double hoursRatio = (d.totalFlightHours() != null ? d.totalFlightHours() : 0.0) / 500.0;
            if (hoursRatio > 1.0) {
                score -= Math.min(20.0, (hoursRatio - 1.0) * 20.0);
            }
            sum += Math.max(0.0, Math.min(100.0, score));
        }
        return (int) Math.round(sum / drones.size());
    }

    private ZonedDateTime estimateAvailableAt(MissionClientVm mission) {
        if (mission == null) {
            return null;
        }
        int dur = mission.estimatedDuration() != null && mission.estimatedDuration() > 0
                ? mission.estimatedDuration()
                : 1800;
        if ("scheduled".equalsIgnoreCase(mission.status()) && mission.scheduledAt() != null) {
            return mission.scheduledAt().plusSeconds(dur);
        }
        if ("executing".equalsIgnoreCase(mission.status())) {
            ZonedDateTime base = mission.createdOn() != null ? mission.createdOn() : ZonedDateTime.now();
            return base.plusSeconds(dur);
        }
        return null;
    }

    private boolean isWithinQuietHours(FleetThresholdsVm thresholds) {
        if (thresholds.quietHoursStart() == null || thresholds.quietHoursEnd() == null) {
            return true;
        }
        int hour = LocalTime.now().getHour();
        int start = thresholds.quietHoursStart();
        int end = thresholds.quietHoursEnd();
        if (start < end) {
            return hour >= start && hour < end;
        }
        return hour >= start || hour < end;
    }

    private void prefetchBatteryLevels(List<String> droneIds, Map<String, Double> activeBatteries, Map<String, Optional<Double>> cache) {
        List<String> missing = droneIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .filter(id -> (activeBatteries == null || activeBatteries.get(id) == null) && !cache.containsKey(id))
                .toList();
        if (missing.isEmpty()) { return; }
        if (missing.size() == 1) {
            String singleId = missing.getFirst();
            Optional<Double> val = interopClient.getLatestBatteryLevel(singleId);
            cache.put(singleId, val != null ? val : Optional.empty());
            return;
        }
        Semaphore limiter = new Semaphore(MAX_CONCURRENT_TELEMETRY_LOOKUPS);
        List<Map.Entry<String, CompletableFuture<Optional<Double>>>> futures = missing.stream()
                .map(id -> Map.entry(id, supplyAsyncWithSecurityContext(() -> {
                    limiter.acquireUninterruptibly();
                    try {
                        Optional<Double> val = interopClient.getLatestBatteryLevel(id);
                        return val != null ? val : Optional.<Double>empty();
                    } finally {
                        limiter.release();
                    }
                })))
                .toList();
        for (var entry : futures) {
            cache.put(entry.getKey(), joinUnchecked(entry.getValue()));
        }
    }

    private static <T> CompletableFuture<T> supplyAsyncWithSecurityContext(Supplier<T> supplier) {
        SecurityContext ctx = SecurityContextHolder.getContext();
        return CompletableFuture.supplyAsync(() -> {
            try {
                SecurityContextHolder.setContext(ctx);
                return supplier.get();
            } finally {
                SecurityContextHolder.clearContext();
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

    private double resolveEffectiveRebalanceBattery(
            String droneId,
            Map<String, Double> activeBatteries,
            Map<String, Optional<Double>> batteryLookupCache) {
        if (droneId == null) {
            return ScoringEngineService.UNKNOWN_LIVE_SOC_PCT;
        }
        Double batchBattery = activeBatteries != null ? activeBatteries.get(droneId) : null;
        if (batchBattery != null) {
            return batchBattery;
        }
        return batteryLookupCache.getOrDefault(droneId, Optional.empty())
                .orElse(ScoringEngineService.UNKNOWN_LIVE_SOC_PCT);
    }

    private List<RebalancingTask> loadOpenRebalancingTasks() {
        List<RebalancingTask> tasks = new ArrayList<>();
        List<RebalancingTask> pending = rebalancingRepository.findByStatusOrderByPriorityDescCreatedOnAsc(RebalancingStatus.PENDING);
        if (pending != null) {
            tasks.addAll(pending);
        }
        List<RebalancingTask> active = rebalancingRepository.findByStatusInOrderByPriorityDescCreatedOnAsc(
                List.of(RebalancingStatus.APPROVED, RebalancingStatus.IN_PROGRESS));
        if (active != null) {
            tasks.addAll(active);
        }
        return tasks;
    }

    private String resolveActorId(String fallback) {
        try {
            return AuthenticationUtils.extractUserId();
        } catch (Exception ignored) {
            return fallback != null && !fallback.isBlank() ? fallback.trim() : "system";
        }
    }

    private record NeedyHubDemand(HubClientVm hub, HubFleetStatusVm status, int effectiveAvailable, int netDeficit) {
    }

    private record DonorHubSupply(HubClientVm hub, HubFleetStatusVm status, List<DroneClientVm> unreservedAvailable, int surplus) {
    }

    private record CandidateDonorDrone(int donorIndex, DroneClientVm drone, double maxUsableRangeM) {
    }

    private record AssignedFlowArc(int donorIndex, int needyIndex, DroneClientVm drone, double distanceMeters, MinCostMaxFlow.Edge edge) {
    }

    private record MatchedRecommendation(RebalancingRecommendationVm recommendation, double distanceMeters) {
    }

    private static final class MinCostMaxFlow {
        private static final long INF = Long.MAX_VALUE / 4;

        private static final class Edge {
            final int to;
            final int rev;
            final int capacity;
            final long cost;
            int flow;

            Edge(int to, int rev, int capacity, long cost) {
                this.to = to;
                this.rev = rev;
                this.capacity = capacity;
                this.cost = cost;
            }

            int residual() {
                return capacity - flow;
            }
        }

        private final List<List<Edge>> graph;

        MinCostMaxFlow(int nodeCount) {
            this.graph = new ArrayList<>(nodeCount);
            for (int i = 0; i < nodeCount; i++) {
                this.graph.add(new ArrayList<>());
            }
        }

        Edge addEdge(int from, int to, int capacity, long cost) {
            Edge forward = new Edge(to, graph.get(to).size(), capacity, cost);
            Edge backward = new Edge(from, graph.get(from).size(), 0, -cost);
            graph.get(from).add(forward);
            graph.get(to).add(backward);
            return forward;
        }

        int sendFlow(int source, int sink, int maxFlow) {
            int n = graph.size();
            long[] potential = new long[n];
            long[] dist = new long[n];
            int[] parentNode = new int[n];
            int[] parentEdge = new int[n];
            int totalFlow = 0;

            while (totalFlow < maxFlow) {
                Arrays.fill(dist, INF);
                Arrays.fill(parentNode, -1);
                dist[source] = 0L;
                PriorityQueue<long[]> pq = new PriorityQueue<>(Comparator.comparingLong(a -> a[0]));
                pq.add(new long[] { 0L, source });

                while (!pq.isEmpty()) {
                    long[] cur = pq.poll();
                    long d = cur[0];
                    int u = (int) cur[1];
                    if (d != dist[u]) {
                        continue;
                    }
                    List<Edge> edges = graph.get(u);
                    for (int i = 0; i < edges.size(); i++) {
                        Edge e = edges.get(i);
                        if (e.residual() <= 0) {
                            continue;
                        }
                        long nd = d + e.cost + potential[u] - potential[e.to];
                        if (nd < dist[e.to]) {
                            dist[e.to] = nd;
                            parentNode[e.to] = u;
                            parentEdge[e.to] = i;
                            pq.add(new long[] { nd, e.to });
                        }
                    }
                }

                if (dist[sink] == INF) {
                    break;
                }
                for (int v = 0; v < n; v++) {
                    if (dist[v] < INF) {
                        potential[v] += dist[v];
                    }
                }
                int add = maxFlow - totalFlow;
                for (int v = sink; v != source; v = parentNode[v]) {
                    Edge e = graph.get(parentNode[v]).get(parentEdge[v]);
                    add = Math.min(add, e.residual());
                }
                for (int v = sink; v != source; v = parentNode[v]) {
                    int u = parentNode[v];
                    Edge e = graph.get(u).get(parentEdge[v]);
                    e.flow += add;
                    graph.get(v).get(e.rev).flow -= add;
                }
                totalFlow += add;
            }
            return totalFlow;
        }
    }
}
