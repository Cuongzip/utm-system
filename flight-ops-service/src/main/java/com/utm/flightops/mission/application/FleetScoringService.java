package com.utm.flightops.mission.application;

import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.fleet.ScoredDroneCandidateVm;

import java.util.List;

public interface FleetScoringService {

    List<ScoredDroneCandidateVm> scoreCandidateDrones(String missionId);

    ScoredDroneCandidateVm getBestCandidate(String missionId);

    default ScoredDroneCandidateVm getBestCandidate(Mission mission, List<PlannedLegSpec> legs) {
        return getBestCandidate(mission.getId());
    }

    default List<ScoredDroneCandidateVm> scoreCandidateDronesForLeg(PlannedLegSpec leg) {
        return List.of();
    }

    default List<ScoredDroneCandidateVm> scoreCandidateDronesForLeg(
            PlannedLegSpec leg,
            List<String> requiredCapabilities) {
        return scoreCandidateDronesForLeg(leg);
    }

    default List<ScoredDroneCandidateVm> scoreDronesForLeg(
            PlannedLegSpec leg,
            List<DroneBriefVm> candidateDrones,
            List<String> requiredCapabilities) {
        return scoreCandidateDronesForLeg(leg, requiredCapabilities);
    }

    default ScoredDroneCandidateVm getBestCandidateForLeg(PlannedLegSpec leg) {
        throw new UnsupportedOperationException("getBestCandidateForLeg not implemented");
    }
}
