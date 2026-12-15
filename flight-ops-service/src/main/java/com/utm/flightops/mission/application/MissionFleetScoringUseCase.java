package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.fleet.api.DroneScoringPort;
import com.utm.flightops.fleet.api.MissionCandidateScoringCommand;
import com.utm.flightops.fleet.api.ScoredCandidateOutput;
import com.utm.flightops.fleet.api.SingleLegScoringCommand;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.fleet.ScoredDroneCandidateVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Slf4j
public class MissionFleetScoringUseCase {

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final DroneClientService droneClientService;
    private final HubClientService hubClientService;
    private final MultiLegRouteSplitter routeSplitter;
    private final DroneScoringPort droneScoringPort;

    public MissionFleetScoringUseCase(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            DroneClientService droneClientService,
            ObjectProvider<HubClientService> hubClientServiceProvider,
            MultiLegRouteSplitter routeSplitter,
            DroneScoringPort droneScoringPort) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.droneClientService = droneClientService;
        this.hubClientService = hubClientServiceProvider.getIfAvailable();
        this.routeSplitter = routeSplitter;
        this.droneScoringPort = droneScoringPort;
    }

    public List<ScoredDroneCandidateVm> scoreCandidateDrones(String missionId) {
        Mission mission = missionRepository.findById(missionId)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));
        List<Waypoint> waypoints = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
        Map<String, HubBriefVm> hubMap = fetchRelevantHubs(mission, waypoints);
        List<PlannedLegSpec> legs = MissionRouteSupport.decomposeIntoLegs(routeSplitter, mission, waypoints, hubMap);
        return scoreDronesForMission(mission, legs);
    }

    public ScoredDroneCandidateVm getBestCandidate(String missionId) {
        Mission mission = missionRepository.findById(missionId)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));
        List<Waypoint> waypoints = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
        Map<String, HubBriefVm> hubMap = fetchRelevantHubs(mission, waypoints);
        List<PlannedLegSpec> legs = MissionRouteSupport.decomposeIntoLegs(routeSplitter, mission, waypoints, hubMap);
        return getBestCandidate(mission, legs);
    }

    public ScoredDroneCandidateVm getBestCandidate(Mission mission, List<PlannedLegSpec> legs) {
        List<ScoredDroneCandidateVm> candidates = scoreDronesForMission(mission, legs);
        return candidates.stream()
                .filter(ScoredDroneCandidateVm::eligible)
                .findFirst()
                .orElseThrow(() -> new BadRequestException(
                        MessageCode.DRONE_NOT_AVAILABLE,
                        "No eligible drone found meeting payload, capability, and battery requirements for mission ID: "
                                + mission.getId()));
    }

    public List<ScoredDroneCandidateVm> scoreCandidateDronesForLeg(PlannedLegSpec leg, List<String> requiredCapabilities) {
        if (leg == null || leg.departureHubId() == null) {
            return List.of();
        }
        List<DroneBriefVm> availableDrones = droneClientService.getAvailableDronesAtHub(leg.departureHubId());
        return scoreDronesForLeg(leg, availableDrones, requiredCapabilities);
    }

    public List<ScoredDroneCandidateVm> scoreDronesForLeg(
            PlannedLegSpec leg,
            List<DroneBriefVm> candidateDrones,
            List<String> requiredCapabilities) {
        if (leg == null || candidateDrones == null || candidateDrones.isEmpty()) {
            return List.of();
        }
        List<ScoredCandidateOutput> scores = droneScoringPort.scoreCandidatesForLeg(
                new SingleLegScoringCommand(
                        MissionDomainMapper.toLegEnergySpec(leg),
                        MissionDomainMapper.toScoringCandidates(candidateDrones),
                        requiredCapabilities));
        return MissionDomainMapper.toCandidateVms(scores);
    }

    public ScoredDroneCandidateVm getBestCandidateForLeg(PlannedLegSpec leg) {
        if (leg == null || leg.departureHubId() == null) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE, "No eligible drone found for leg");
        }
        return scoreCandidateDronesForLeg(leg, List.of()).stream()
                .filter(ScoredDroneCandidateVm::eligible)
                .findFirst()
                .orElseThrow(() -> new BadRequestException(
                        MessageCode.DRONE_NOT_AVAILABLE,
                        "No eligible drone found at hub " + leg.departureHubId()
                                + " for leg " + (leg.legIndex() + 1)));
    }

    private List<ScoredDroneCandidateVm> scoreDronesForMission(Mission mission, List<PlannedLegSpec> legs) {
        List<DroneBriefVm> availableDrones = droneClientService.getAvailableDronesAtHub(mission.getDepartureHubId());
        if (availableDrones.isEmpty()) {
            log.info("No available drones returned from Drone service at hub ID: {}", mission.getDepartureHubId());
            return List.of();
        }
        List<ScoredCandidateOutput> scores = droneScoringPort.scoreCandidatesForMission(
                new MissionCandidateScoringCommand(
                        mission.getDepartureHubId(),
                        mission.getPayloadWeightKg(),
                        MissionDomainMapper.toLegEnergySpecs(legs),
                        MissionDomainMapper.toScoringCandidates(availableDrones),
                        mission.getRequiredCapabilities()));
        return MissionDomainMapper.toCandidateVms(scores);
    }

    private Map<String, HubBriefVm> fetchRelevantHubs(Mission mission, List<Waypoint> waypoints) {
        if (hubClientService == null) {
            return Map.of();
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
        return hubClientService.getHubsByIds(hubIds);
    }
}
