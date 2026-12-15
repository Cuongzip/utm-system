package com.utm.flightops.fleet.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.AlternativeDroneVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.AssignDronePostVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.AssignmentResultVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.FleetAssignmentVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.RejectAssignmentPostVm;
import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.HubClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.MissionClientVm;
import com.utm.flightops.fleet.api.viewmodel.config.ScoringWeightsVm;
import com.utm.flightops.fleet.api.viewmodel.overview.DroneAvailabilityVm;
import com.utm.flightops.fleet.application.ScoringEngineService.MissionRequirements;
import com.utm.flightops.fleet.application.ScoringEngineService.ScoredDrone;
import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.domain.model.AssignedByType;
import com.utm.flightops.fleet.domain.model.AssignmentStatus;
import com.utm.flightops.fleet.domain.model.RebalancingStatus;
import com.utm.flightops.fleet.infrastructure.client.FleetInteropClientService;
import com.utm.flightops.fleet.infrastructure.concurrency.FleetAsyncExecutor;
import com.utm.flightops.fleet.infrastructure.mapper.FleetMapper;
import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetAssignment;
import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetConfiguration;
import com.utm.flightops.fleet.infrastructure.persistence.entity.RebalancingTask;
import com.utm.flightops.fleet.infrastructure.persistence.repository.FleetAssignmentRepository;
import com.utm.flightops.fleet.infrastructure.persistence.repository.RebalancingTaskRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
public class FleetAssignmentUseCase {

    private final FleetAssignmentRepository assignmentRepository;
    private final RebalancingTaskRepository rebalancingRepository;
    private final ScoringEngineService scoringEngineService;
    private final UnifiedDroneScoringEngine unifiedScoringEngine;
    private final FleetInteropClientService interopClient;
    private final FleetAsyncExecutor asyncExecutor;
    private final FleetOverviewUseCase overviewUseCase;
    private final FleetConfigUseCase configUseCase;
    private final FleetMapper fleetMapper;
    private final TransactionTemplate transactionTemplate;

    public FleetAssignmentUseCase(
            FleetAssignmentRepository assignmentRepository,
            RebalancingTaskRepository rebalancingRepository,
            ScoringEngineService scoringEngineService,
            UnifiedDroneScoringEngine unifiedScoringEngine,
            FleetInteropClientService interopClient,
            FleetAsyncExecutor asyncExecutor,
            FleetOverviewUseCase overviewUseCase,
            FleetConfigUseCase configUseCase,
            FleetMapper fleetMapper,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.assignmentRepository = assignmentRepository;
        this.rebalancingRepository = rebalancingRepository;
        this.scoringEngineService = scoringEngineService;
        this.unifiedScoringEngine = unifiedScoringEngine;
        this.interopClient = interopClient;
        this.asyncExecutor = asyncExecutor;
        this.overviewUseCase = overviewUseCase;
        this.configUseCase = configUseCase;
        this.fleetMapper = fleetMapper;
        this.transactionTemplate = transactionTemplateProvider != null
                ? transactionTemplateProvider.getIfAvailable()
                : null;
    }

    public AssignmentResultVm assignDrone(AssignDronePostVm postVm) {
        if (postVm == null || postVm.missionId() == null || postVm.missionId().isBlank()) {
            throw new BadRequestException(MessageCode.MISSION_NOT_FOUND, "Mission ID is required");
        }
        MissionClientVm mission = interopClient.getMissionById(postVm.missionId())
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", postVm.missionId()));

        CompletableFuture<HubClientVm> depHubFuture = asyncExecutor.supplyAsync(() -> interopClient.getHubById(mission.departureHubId()).orElse(null));
        CompletableFuture<List<DroneClientVm>> dronesFuture = asyncExecutor.supplyAsync(() -> interopClient.getAllDrones(null));
        CompletableFuture<List<MissionClientVm>> executingFuture = asyncExecutor.supplyAsync(() -> interopClient.getMissionsByStatus("executing"));
        CompletableFuture<List<MissionClientVm>> scheduledFuture = asyncExecutor.supplyAsync(() -> interopClient.getMissionsByStatus("scheduled"));
        CompletableFuture<List<HubClientVm>> allHubsFuture = asyncExecutor.supplyAsync(interopClient::getAllHubs);
        CompletableFuture<Map<String, Double>> activeBatteriesFuture = asyncExecutor.supplyAsync(interopClient::getActiveBatteryLevelsByDrone);

        ScoringWeightsVm weights = executeInTransaction(() -> {
            FleetConfiguration config = configUseCase.ensureActiveConfig();
            return config.getWeights() != null ? config.getWeights() : ScoringWeightsVm.balancedDefault();
        });

        HubClientVm depHub = asyncExecutor.joinUnchecked(depHubFuture);
        if (depHub == null) {
            String reason = "Departure hub not found";
            return new AssignmentResultVm(false, null, null, List.of(), reason,
                    new LocalizedMessageVm("FLEET_ASSIGN_DEP_HUB_NOT_FOUND", reason));
        }

        List<DroneClientVm> allDrones = asyncExecutor.joinUnchecked(dronesFuture);
        List<DroneAvailabilityVm> availabilities = overviewUseCase.buildDroneAvailabilities(
                allDrones, asyncExecutor.joinUnchecked(executingFuture), asyncExecutor.joinUnchecked(scheduledFuture));
        List<DroneClientVm> candidatePool = availabilities.stream()
                .filter(da -> da.currentMissionId() == null)
                .map(DroneAvailabilityVm::drone)
                .toList();
        if (candidatePool.isEmpty()) {
            String reason = "No unassigned drones available in fleet";
            return new AssignmentResultVm(false, null, null, List.of(), reason,
                    new LocalizedMessageVm("FLEET_ASSIGN_NO_UNASSIGNED_DRONES", reason));
        }

        Set<String> reservedDroneIds = collectReservedDroneIds();
        Map<String, HubClientVm> hubMap = asyncExecutor.joinUnchecked(allHubsFuture).stream()
                .collect(Collectors.toMap(HubClientVm::id, h -> h, (a, b) -> a));
        MissionRequirements req = new MissionRequirements(
                mission.departureHubId(), depHub.latitude(), depHub.longitude(),
                mission.estimatedDistance(), mission.estimatedDuration(),
                mission.payloadWeightKg(), mission.requiredCapabilities());

        Map<String, Double> liveBatteries = resolveLiveBatteries(
                candidatePool, req, hubMap, reservedDroneIds, asyncExecutor.joinUnchecked(activeBatteriesFuture));

        double avgHours = unifiedScoringEngine.calculateAverageFlightHours(
                allDrones.stream().map(ScoringEngineService::toDroneProfile).toList());
        List<ScoredDrone> scored = scoringEngineService.scoreDrones(
                candidatePool, req, weights, hubMap, liveBatteries, avgHours, reservedDroneIds);
        List<ScoredDrone> eligible = scored.stream().filter(ScoredDrone::eligible).toList();
        if (eligible.isEmpty()) {
            return buildNoEligibleResult(scored);
        }

        boolean manualOverride = postVm.operatorOverride() != null && !postVm.operatorOverride().isBlank();
        ScoredDrone selected;
        if (manualOverride) {
            String overrideId = postVm.operatorOverride().trim();
            Optional<ScoredDrone> match = eligible.stream().filter(sd -> overrideId.equals(sd.drone().id())).findFirst();
            if (match.isEmpty()) {
                String reason = "Operator-selected drone is not eligible";
                return new AssignmentResultVm(false, null, null, scoringEngineService.formatAlternatives(eligible, 5),
                        reason, new LocalizedMessageVm("FLEET_ASSIGN_OVERRIDE_INELIGIBLE", reason));
            }
            selected = match.get();
        } else {
            selected = eligible.getFirst();
        }

        List<AlternativeDroneVm> alternatives = scoringEngineService.formatAlternatives(
                eligible.stream().filter(sd -> !sd.drone().id().equals(selected.drone().id())).toList(), 4);
        FleetAssignment assignment = fleetMapper.toAssignmentEntity(
                mission.id(), selected.drone().id(), selected.scores(), weights, selected.finalScore(),
                manualOverride ? AssignedByType.OPERATOR : AssignedByType.SYSTEM,
                manualOverride ? resolveActorId(null) : null, alternatives);
        FleetAssignment saved = executeInTransaction(() -> assignmentRepository.save(assignment));
        return new AssignmentResultVm(true, fleetMapper.toAssignmentVm(saved), selected.drone(), alternatives, null);
    }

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
                    ? postVm.reason().trim() : "Rejected by operator");
            assignment.setOperatorId(resolveActorId(assignment.getOperatorId()));
            return assignmentRepository.save(assignment);
        });
        if (postVm != null && postVm.alternativeDroneId() != null && !postVm.alternativeDroneId().isBlank()) {
            AssignmentResultVm reassigned = assignDrone(
                    new AssignDronePostVm(saved.getMissionId(), postVm.alternativeDroneId().trim()));
            if (reassigned.success() && reassigned.assignment() != null) {
                return reassigned.assignment();
            }
        }
        return fleetMapper.toAssignmentVm(saved);
    }

    @Transactional(readOnly = true)
    public List<FleetAssignmentVm> getAssignmentHistory(String missionId) {
        return fleetMapper.toAssignmentVmList(assignmentRepository.findByMissionIdOrderByCreatedOnDesc(missionId));
    }

    private Map<String, Double> resolveLiveBatteries(
            List<DroneClientVm> candidatePool, MissionRequirements req, Map<String, HubClientVm> hubMap,
            Set<String> reservedDroneIds, Map<String, Double> activeBatteries) {
        Map<String, Double> hubDistances = scoringEngineService.computeHubDistances(req, hubMap);
        Set<String> normalizedCaps = scoringEngineService.normalizeCapabilities(req.requiredCapabilities());
        List<String> eligibleIds = candidatePool.stream()
                .filter(d -> scoringEngineService.checkStaticIneligibility(
                        d, req, hubDistances, normalizedCaps, reservedDroneIds) == null)
                .map(DroneClientVm::id)
                .toList();
        Map<String, Optional<Double>> fetched = new HashMap<>();
        asyncExecutor.prefetchBatteryLevels(eligibleIds, activeBatteries, fetched);
        Map<String, Double> live = new HashMap<>();
        for (String droneId : eligibleIds) {
            Double batch = activeBatteries != null ? activeBatteries.get(droneId) : null;
            if (batch != null) {
                live.put(droneId, batch);
            } else {
                fetched.getOrDefault(droneId, Optional.empty()).ifPresent(b -> live.put(droneId, b));
            }
        }
        return live;
    }

    private AssignmentResultVm buildNoEligibleResult(List<ScoredDrone> scored) {
        ScoredDrone top = scored.isEmpty() ? null : scored.getFirst();
        String detail = top != null && top.ineligibilityReason() != null ? top.ineligibilityReason() : "";
        LocalizedMessageVm detailMsg = top != null ? top.ineligibilityMessage() : null;
        String reason = ("No eligible drones found. " + detail).trim();
        LocalizedMessageVm reasonMsg;
        if (detailMsg != null) {
            reasonMsg = new LocalizedMessageVm(
                    "FLEET_ASSIGN_NO_ELIGIBLE_DRONES_DETAIL",
                    Map.of("detailCode", detailMsg.code(), "detailParams", detailMsg.params(),
                            "detail", detailMsg.defaultMessage()),
                    reason);
        } else if (!detail.isBlank()) {
            reasonMsg = new LocalizedMessageVm("FLEET_ASSIGN_NO_ELIGIBLE_DRONES_DETAIL", Map.of("detail", detail), reason);
        } else {
            reasonMsg = new LocalizedMessageVm("FLEET_ASSIGN_NO_ELIGIBLE_DRONES", reason);
        }
        return new AssignmentResultVm(false, null, null, scoringEngineService.formatAlternatives(scored, 5), reason, reasonMsg);
    }

    private Set<String> collectReservedDroneIds() {
        Set<String> reserved = new HashSet<>();
        addDroneIds(reserved, rebalancingRepository.findByStatusOrderByPriorityDescCreatedOnAsc(RebalancingStatus.PENDING));
        addDroneIds(reserved, rebalancingRepository.findByStatusInOrderByPriorityDescCreatedOnAsc(
                List.of(RebalancingStatus.APPROVED, RebalancingStatus.IN_PROGRESS)));
        return reserved;
    }

    private void addDroneIds(Set<String> target, List<RebalancingTask> tasks) {
        if (tasks == null) return;
        for (RebalancingTask t : tasks) {
            if (t.getDroneId() != null && !t.getDroneId().isBlank()) target.add(t.getDroneId());
        }
    }

    private <T> T executeInTransaction(Supplier<T> work) {
        return transactionTemplate != null ? transactionTemplate.execute(s -> work.get()) : work.get();
    }

    private String resolveActorId(String fallback) {
        try {
            return AuthenticationUtils.extractUserId();
        } catch (Exception ignored) {
            return fallback != null && !fallback.isBlank() ? fallback.trim() : "system";
        }
    }
}
