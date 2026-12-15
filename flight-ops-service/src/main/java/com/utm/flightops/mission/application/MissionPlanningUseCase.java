package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionPlanVm;
import com.utm.flightops.mission.api.viewmodel.execution.PlannedLegVm;
import com.utm.flightops.mission.api.viewmodel.fleet.ScoredDroneCandidateVm;
import com.utm.flightops.mission.domain.engine.HubGraphBridge;
import com.utm.flightops.mission.domain.engine.HubStopoverPlanner;
import com.utm.flightops.mission.domain.engine.MissionEnergyCalculator;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.BatteryCycleSegmentDomain;
import com.utm.flightops.mission.domain.model.ExecutionMode;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.infrastructure.client.AirspaceClientService;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

@Service
public class MissionPlanningUseCase {

    private static final double DEFAULT_USABLE_WH = MissionEnergyCalculator.DEFAULT_BATTERY_CAPACITY_WH
            * (1.0 - MissionEnergyCalculator.RESERVE_FRACTION);
    private static final int MAX_CONCURRENT_PLAN_TASKS = 8;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final DroneClientService droneClientService;
    private final FleetScoringService fleetScoringService;
    private final HubClientService hubClientService;
    private final AirspaceClientService airspaceClientService;
    private final MultiLegRouteSplitter routeSplitter;
    private final HubStopoverPlanner hubStopoverPlanner;
    private final HubGraphBridge hubGraphBridge;

    public MissionPlanningUseCase(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            DroneClientService droneClientService,
            FleetScoringService fleetScoringService,
            ObjectProvider<HubClientService> hubClientServiceProvider,
            ObjectProvider<AirspaceClientService> airspaceClientServiceProvider,
            MultiLegRouteSplitter routeSplitter,
            HubStopoverPlanner hubStopoverPlanner,
            HubGraphBridge hubGraphBridge) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.droneClientService = droneClientService;
        this.fleetScoringService = fleetScoringService;
        this.hubClientService = hubClientServiceProvider.getIfAvailable();
        this.airspaceClientService = airspaceClientServiceProvider.getIfAvailable();
        this.routeSplitter = routeSplitter;
        this.hubStopoverPlanner = hubStopoverPlanner;
        this.hubGraphBridge = hubGraphBridge;
    }

    public MissionExecutionPlanVm getExecutionPlan(String missionId, boolean autoSplitByRange) {
        Mission mission = missionRepository.findById(missionId)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));
        List<Waypoint> waypoints = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
        if (waypoints.size() < 2 || MissionExecutionSupport.isEmptySameHubLoop(mission, waypoints)) {
            throw new BadRequestException(MessageCode.MISSION_WAYPOINTS_LESS_THAN_TWO,
                    "Mission must have at least 2 distinct route waypoints to plan execution");
        }

        MissionExecutionSupport.LoadedHubs loadedHubs =
                MissionExecutionSupport.loadMissionHubsAndActive(mission, waypoints, hubClientService);
        Map<String, HubBriefVm> hubMap = loadedHubs.hubMap();
        List<HubBriefVm> activeHubs = loadedHubs.activeHubs();
        if (autoSplitByRange && !activeHubs.isEmpty()) {
            DroneBriefVm refDrone = resolveReferenceDroneForPlanSplit(mission);
            MissionExecutionSupport.SplitWaypointsResult split = MissionExecutionSupport.splitWaypointsWithHubs(
                    hubStopoverPlanner, mission, waypoints, hubMap, activeHubs, refDrone, StopoverType.RECHARGE);
            waypoints = split.plannedWaypoints();
            hubMap = split.enrichedHubMap();
        }

        List<PlannedLegSpec> legSpecs = MissionRouteSupport.decomposeIntoLegs(routeSplitter, mission, waypoints, hubMap);
        List<String> globalWarnings = new ArrayList<>();
        List<LocalizedMessageVm> warningMessages = new ArrayList<>();
        addCumulativeEnergyWarnings(legSpecs, globalWarnings, warningMessages);

        Map<String, HubBriefVm> originals = indexHubs(hubMap, activeHubs);
        List<MissionHubNode> activeHubNodes = MissionDomainMapper.toHubNodes(activeHubs);
        Map<String, MissionHubNode> finalHubNodes = MissionDomainMapper.toHubNodeMap(hubMap);

        record LegEvalFutures(
                CompletableFuture<List<String>> airspaceFuture,
                CompletableFuture<List<ScoredDroneCandidateVm>> candidatesFuture) {}
        Semaphore limiter = new Semaphore(MAX_CONCURRENT_PLAN_TASKS);
        List<String> reqCaps = mission.getRequiredCapabilities();
        boolean hasReqCaps = reqCaps != null && !reqCaps.isEmpty();
        List<LegEvalFutures> evalFutures = new ArrayList<>(legSpecs.size());
        for (PlannedLegSpec leg : legSpecs) {
            List<double[]> anchoredPath = routeSplitter.buildAnchoredCoordinates(
                    MissionDomainMapper.toWaypointNodes(leg.waypoints()),
                    finalHubNodes.get(leg.departureHubId()),
                    finalHubNodes.get(leg.arrivalHubId()));
            CompletableFuture<List<String>> airspaceFuture = airspaceClientService != null
                    ? supplyAsyncLimited(limiter, () -> airspaceClientService.checkPathSafety(anchoredPath))
                    : CompletableFuture.completedFuture(List.of());
            CompletableFuture<List<ScoredDroneCandidateVm>> candidatesFuture = supplyAsyncLimited(limiter, () ->
                    hasReqCaps ? fleetScoringService.scoreCandidateDronesForLeg(leg, reqCaps)
                            : fleetScoringService.scoreCandidateDronesForLeg(leg));
            evalFutures.add(new LegEvalFutures(airspaceFuture, candidatesFuture));
        }

        List<PlannedLegVm> plannedLegs = new ArrayList<>(legSpecs.size());
        double totalDistance = 0.0;
        long totalDurationSec = 0L;
        double totalEnergyWh = 0.0;
        boolean allFeasible = true;
        boolean hasRelayHandoff = false;

        for (int i = 0; i < legSpecs.size(); i++) {
            PlannedLegSpec leg = legSpecs.get(i);
            if (leg.stopoverType() == StopoverType.RELAY_HANDOFF) {
                hasRelayHandoff = true;
            }
            HubBriefVm depHub = hubMap.get(leg.departureHubId());
            HubBriefVm arrHub = hubMap.get(leg.arrivalHubId());
            List<String> airspaceWarnings = joinUnchecked(evalFutures.get(i).airspaceFuture());
            if (airspaceWarnings == null) {
                airspaceWarnings = List.of();
            }
            boolean airspaceSafe = airspaceWarnings.isEmpty();
            if (!airspaceSafe) {
                allFeasible = false;
                int legNum = leg.legIndex() + 1;
                String msg = "Leg " + legNum + " has restricted airspace violations";
                globalWarnings.add(msg);
                warningMessages.add(new LocalizedMessageVm("MISSION_WARN_LEG_AIRSPACE", Map.of("leg", legNum), msg));
            }
            List<ScoredDroneCandidateVm> candidates = joinUnchecked(evalFutures.get(i).candidatesFuture());
            if (candidates == null) {
                candidates = List.of();
            }
            boolean hasEligibleDrone = candidates.stream().anyMatch(ScoredDroneCandidateVm::eligible);
            List<HubBriefVm> recommendedChargingHubs = List.of();
            if (!hasEligibleDrone && leg.estimatedEnergyWh() > DEFAULT_USABLE_WH) {
                if (depHub != null && arrHub != null && depHub.latitude() != null && arrHub.latitude() != null) {
                    recommendedChargingHubs = hubGraphBridge.findHubChainDijkstra(
                                    depHub.id(), depHub.latitude(), depHub.longitude(),
                                    arrHub.id(), arrHub.latitude(), arrHub.longitude(),
                                    0.0, leg.payloadWeightKg(), DEFAULT_USABLE_WH, null, 1.0, activeHubNodes)
                            .stream().map(node -> MissionDomainMapper.toHubVm(node, originals)).toList();
                }
                int legNum = leg.legIndex() + 1;
                String msg = "Leg " + legNum
                        + " exceeds single-charge battery range; call POST /waypoints/auto-plan-hubs or enable autoSplitByRange";
                globalWarnings.add(msg);
                warningMessages.add(new LocalizedMessageVm("MISSION_WARN_LEG_RANGE", Map.of("leg", legNum), msg));
            }
            if (!hasEligibleDrone) {
                allFeasible = false;
            }
            long legDurationSec = routeSplitter.computeLegDurationSeconds(
                    MissionDomainMapper.toLegDomain(leg), null, finalHubNodes);
            totalDistance += leg.distanceMeters();
            totalDurationSec += legDurationSec + (leg.groundTimeMinutes() * 60L);
            totalEnergyWh += leg.estimatedEnergyWh();
            plannedLegs.add(new PlannedLegVm(
                    leg.legIndex(), leg.departureHubId(), depHub != null ? depHub.name() : null,
                    leg.arrivalHubId(), arrHub != null ? arrHub.name() : null,
                    leg.stopoverType(), leg.groundTimeMinutes(), leg.distanceMeters(), legDurationSec,
                    leg.payloadWeightKg(), leg.estimatedEnergyWh(), airspaceSafe, airspaceWarnings,
                    candidates, recommendedChargingHubs));
        }

        ExecutionMode recommendedMode = hasRelayHandoff
                ? ExecutionMode.MULTI_DRONE_RELAY : ExecutionMode.SAME_DRONE_SEQUENTIAL;
        return new MissionExecutionPlanVm(
                mission.getId(), mission.getName(), recommendedMode, plannedLegs.size(),
                Math.round(totalDistance * 100.0) / 100.0, totalDurationSec,
                Math.round(totalEnergyWh * 10.0) / 10.0, allFeasible,
                globalWarnings, plannedLegs, warningMessages);
    }

    private void addCumulativeEnergyWarnings(
            List<PlannedLegSpec> legSpecs, List<String> globalWarnings, List<LocalizedMessageVm> warningMessages) {
        List<BatteryCycleSegmentDomain> segments = routeSplitter.calculateCumulativeBatterySegments(
                MissionDomainMapper.toLegDomains(legSpecs), null, 1.0);
        for (BatteryCycleSegmentDomain seg : segments) {
            if (seg.legIndices().size() > 1 && seg.cumulativeEnergyWh() > DEFAULT_USABLE_WH) {
                int startLeg = seg.startLegIndex() + 1;
                int endLeg = seg.endLegIndex() + 1;
                String msg = String.format(Locale.US,
                        "Consecutive non-charging legs %d-%d require %.1f Wh cumulative (> %.1f Wh default usable); add a RECHARGE/BATTERY_SWAP hub stopover or call /waypoints/auto-plan-hubs",
                        startLeg, endLeg, seg.cumulativeEnergyWh(), DEFAULT_USABLE_WH);
                globalWarnings.add(msg);
                warningMessages.add(new LocalizedMessageVm(
                        "MISSION_WARN_CUMULATIVE_ENERGY",
                        Map.of("startLeg", startLeg, "endLeg", endLeg,
                                "cumulativeWh", String.format(Locale.US, "%.1f", seg.cumulativeEnergyWh()),
                                "usableWh", String.format(Locale.US, "%.1f", DEFAULT_USABLE_WH)),
                        msg));
            }
        }
    }

    private DroneBriefVm resolveReferenceDroneForPlanSplit(Mission mission) {
        if (droneClientService == null || mission.getDroneId() == null || mission.getDroneId().isBlank()) {
            return null;
        }
        return droneClientService.getDroneById(mission.getDroneId().trim()).orElse(null);
    }

    private static Map<String, HubBriefVm> indexHubs(Map<String, HubBriefVm> hubMap, List<HubBriefVm> activeHubs) {
        Map<String, HubBriefVm> originals = new LinkedHashMap<>(hubMap != null ? hubMap : Map.of());
        if (activeHubs != null) {
            for (HubBriefVm h : activeHubs) {
                if (h != null && h.id() != null) {
                    originals.putIfAbsent(h.id(), h);
                }
            }
        }
        return originals;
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
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException re) {
                throw re;
            }
            if (ex.getCause() instanceof Error err) {
                throw err;
            }
            throw ex;
        }
    }
}
