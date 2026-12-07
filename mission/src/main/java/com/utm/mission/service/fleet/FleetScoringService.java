package com.utm.mission.service.fleet;

import com.utm.mission.model.Mission;
import com.utm.mission.util.MissionLegUtils;
import com.utm.mission.viewmodel.client.DroneBriefVm;
import com.utm.mission.viewmodel.fleet.ScoredDroneCandidateVm;

import java.util.List;

public interface FleetScoringService {

    List<ScoredDroneCandidateVm> scoreCandidateDrones(String missionId);

    ScoredDroneCandidateVm getBestCandidate(String missionId);

    default ScoredDroneCandidateVm getBestCandidate(Mission mission, List<MissionLegUtils.PlannedLegSpec> legs) {
        return getBestCandidate(mission.getId());
    }

    default List<ScoredDroneCandidateVm> scoreCandidateDronesForLeg(MissionLegUtils.PlannedLegSpec leg) {
        return List.of();
    }

    default List<ScoredDroneCandidateVm> scoreCandidateDronesForLeg(
            MissionLegUtils.PlannedLegSpec leg,
            List<String> requiredCapabilities) {
        return scoreCandidateDronesForLeg(leg);
    }

    default List<ScoredDroneCandidateVm> scoreDronesForLeg(
            MissionLegUtils.PlannedLegSpec leg,
            List<DroneBriefVm> candidateDrones,
            List<String> requiredCapabilities) {
        return scoreCandidateDronesForLeg(leg, requiredCapabilities);
    }

    default ScoredDroneCandidateVm getBestCandidateForLeg(MissionLegUtils.PlannedLegSpec leg) {
        throw new UnsupportedOperationException("getBestCandidateForLeg not implemented");
    }
}
