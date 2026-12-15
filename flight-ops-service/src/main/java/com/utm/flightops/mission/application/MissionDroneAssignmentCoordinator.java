package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.execution.LegDroneAssignmentVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutePostVm;
import com.utm.flightops.mission.api.viewmodel.fleet.ScoredDroneCandidateVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.engine.RelayAssignmentOptimizer;
import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.ExecutionMode;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@Slf4j
public class MissionDroneAssignmentCoordinator {

    private final DroneClientService droneClientService;
    private final FleetScoringService fleetScoringService;
    private final MultiLegRouteSplitter routeSplitter;
    private final RelayAssignmentOptimizer relayOptimizer;

    public MissionDroneAssignmentCoordinator(
            DroneClientService droneClientService,
            FleetScoringService fleetScoringService,
            MultiLegRouteSplitter routeSplitter,
            RelayAssignmentOptimizer relayOptimizer) {
        this.droneClientService = droneClientService;
        this.fleetScoringService = fleetScoringService;
        this.routeSplitter = routeSplitter;
        this.relayOptimizer = relayOptimizer;
    }

    record ResolvedAssignments(Map<Integer, String> legDroneIds, Map<Integer, DroneBriefVm> legDrones) {
    }

    ExecutionMode resolveExecutionMode(MissionExecutePostVm postVm, List<PlannedLegSpec> legs) {
        if (postVm.executionMode() != null) {
            return postVm.executionMode();
        }
        if (postVm.legAssignments() != null && !postVm.legAssignments().isEmpty()) {
            return ExecutionMode.MULTI_DRONE_RELAY;
        }
        boolean hasRelayStop = legs.stream().anyMatch(l -> l.stopoverType() == StopoverType.RELAY_HANDOFF);
        return hasRelayStop ? ExecutionMode.MULTI_DRONE_RELAY : ExecutionMode.SAME_DRONE_SEQUENTIAL;
    }

    ResolvedAssignments resolveLegDroneAssignments(
            Mission mission,
            MissionExecutePostVm postVm,
            ExecutionMode mode,
            List<PlannedLegSpec> legs,
            Map<String, HubBriefVm> hubMap,
            ZonedDateTime initialDepartureTime,
            DroneBriefVm preloadedRefDrone) {
        if (mode == ExecutionMode.MULTI_DRONE_RELAY) {
            return resolveMultiDroneRelayAssignments(mission, postVm, legs, hubMap, initialDepartureTime);
        }

        Map<Integer, String> assignments = new HashMap<>();
        Map<Integer, DroneBriefVm> drones = new HashMap<>();
        double maxRequiredPayload = legs.stream()
                .mapToDouble(PlannedLegSpec::payloadWeightKg)
                .max()
                .orElse(mission.getPayloadWeightKg() != null ? mission.getPayloadWeightKg() : 0.0);

        String requestedDroneId = (postVm.droneId() != null && !postVm.droneId().isBlank()) ? postVm.droneId().trim()
                : (mission.getDroneId() != null && !mission.getDroneId().isBlank() ? mission.getDroneId().trim() : null);
        String firstDepartureHub = !legs.isEmpty() ? legs.getFirst().departureHubId() : mission.getDepartureHubId();

        String singleDroneId;
        DroneBriefVm singleDrone = null;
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
            MissionExecutionSupport.validateDroneAvailability(singleDrone, singleDroneId, maxRequiredPayload);
            if (singleDrone.currentHubId() != null && !singleDrone.currentHubId().isBlank()
                    && firstDepartureHub != null && !firstDepartureHub.equals(singleDrone.currentHubId())) {
                throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                        "droneHubId", singleDrone.currentHubId(), "departureHubId", firstDepartureHub);
            }
        }

        for (PlannedLegSpec leg : legs) {
            assignments.put(leg.legIndex(), singleDroneId);
            if (singleDrone != null) {
                drones.put(leg.legIndex(), singleDrone);
            }
        }
        return new ResolvedAssignments(assignments, drones);
    }

    private ResolvedAssignments resolveMultiDroneRelayAssignments(
            Mission mission, MissionExecutePostVm postVm, List<PlannedLegSpec> legs,
            Map<String, HubBriefVm> hubMap, ZonedDateTime initialDepartureTime) {
        Map<Integer, String> explicit = new HashMap<>();
        if (postVm.legAssignments() != null) {
            for (LegDroneAssignmentVm item : postVm.legAssignments()) {
                if (item != null && item.droneId() != null && !item.droneId().isBlank()) {
                    explicit.put(item.legIndex(), item.droneId().trim());
                }
            }
        }
        Map<String, MissionHubNode> hubNodes = MissionDomainMapper.toHubNodeMap(hubMap);
        Map<String, DroneBriefVm> droneCatalog = new LinkedHashMap<>();
        if (!legs.isEmpty() && legs.stream().allMatch(l -> explicit.containsKey(l.legIndex()))) {
            return RelayScheduleValidator.resolveAllExplicit(
                    legs, explicit, hubNodes, initialDepartureTime, droneCatalog, droneClientService, routeSplitter);
        }

        int legCount = legs.size();
        ZonedDateTime[] legDepTimes = new ZonedDateTime[legCount];
        ZonedDateTime[] legReadyAfter = new ZonedDateTime[legCount];
        RelayScheduleValidator.validatePinnedSchedule(
                legs, explicit, hubNodes, initialDepartureTime, droneCatalog,
                legDepTimes, legReadyAfter, droneClientService, routeSplitter);

        Map<String, List<DroneBriefVm>> dronesByHub = fetchHubDronePools(legs, droneCatalog);
        List<String> droneIds = new ArrayList<>(droneCatalog.keySet());
        Map<String, Integer> droneIndexById = new LinkedHashMap<>();
        for (int i = 0; i < droneIds.size(); i++) {
            droneIndexById.put(droneIds.get(i), i);
        }

        List<String> reqCaps = mission.getRequiredCapabilities();
        boolean hasReqCaps = reqCaps != null && !reqCaps.isEmpty();
        Set<String> normalizedReqCaps = RelayAssignmentOptimizer.normalizeCapabilitySet(reqCaps);
        List<Map<Integer, Long>> directScoresByLeg = new ArrayList<>(legCount);
        Map<String, Double> fallbackMaxPayload = new HashMap<>();

        for (PlannedLegSpec leg : legs) {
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
                    ? dronesByHub.getOrDefault(leg.departureHubId(), List.of()) : List.of();
            List<ScoredDroneCandidateVm> scored = !hubDrones.isEmpty()
                    ? fleetScoringService.scoreDronesForLeg(leg, hubDrones, reqCaps)
                    : (hasReqCaps ? fleetScoringService.scoreCandidateDronesForLeg(leg, reqCaps)
                            : fleetScoringService.scoreCandidateDronesForLeg(leg));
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
                    legScoreMap.put(dIdx, Math.round(Math.max(0.0, cand.finalScore()) * 100.0));
                }
            }
        }

        Map<String, DroneEnergyProfile> profileCatalog = new LinkedHashMap<>(droneCatalog.size());
        for (Map.Entry<String, DroneBriefVm> e : droneCatalog.entrySet()) {
            profileCatalog.put(e.getKey(), MissionDomainMapper.toDroneProfile(e.getValue()));
        }
        int[] assignedIdxByLeg = relayOptimizer.solveRelayMcmfWithValidation(
                MissionDomainMapper.toLegDomains(legs), explicit, droneIds, profileCatalog,
                fallbackMaxPayload, normalizedReqCaps, directScoresByLeg, legDepTimes, legReadyAfter);
        if (assignedIdxByLeg == null) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE,
                    "No conflict-free eligible drone assignment available for mission " + mission.getId());
        }

        Map<Integer, String> assignments = new HashMap<>();
        Map<Integer, DroneBriefVm> drones = new HashMap<>();
        for (int i = 0; i < legCount; i++) {
            PlannedLegSpec leg = legs.get(i);
            String assignedId = droneIds.get(assignedIdxByLeg[i]);
            assignments.put(leg.legIndex(), assignedId);
            DroneBriefVm brief = droneCatalog.get(assignedId);
            if (brief != null) {
                drones.put(leg.legIndex(), brief);
            }
        }
        return new ResolvedAssignments(assignments, drones);
    }

    private Map<String, List<DroneBriefVm>> fetchHubDronePools(
            List<PlannedLegSpec> legs, Map<String, DroneBriefVm> droneCatalog) {
        Map<String, List<DroneBriefVm>> dronesByHub = new LinkedHashMap<>();
        for (PlannedLegSpec leg : legs) {
            String depHubId = leg.departureHubId();
            if (depHubId != null && !depHubId.isBlank() && !dronesByHub.containsKey(depHubId)) {
                List<DroneBriefVm> fetched = droneClientService.getAvailableDronesAtHub(depHubId);
                List<DroneBriefVm> safeList = fetched != null ? fetched : List.of();
                dronesByHub.put(depHubId, safeList);
                for (DroneBriefVm d : safeList) {
                    if (d != null && d.id() != null) { droneCatalog.putIfAbsent(d.id(), d); }
                }
            }
        }
        return dronesByHub;
    }
}
