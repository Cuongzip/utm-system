package com.utm.flightops.mission.application;

import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.fleet.ScoredDroneCandidateVm;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class FleetScoringServiceImpl implements FleetScoringService {

    private final MissionFleetScoringUseCase scoringUseCase;

    public FleetScoringServiceImpl(MissionFleetScoringUseCase scoringUseCase) {
        this.scoringUseCase = scoringUseCase;
    }

    @Override
    public List<ScoredDroneCandidateVm> scoreCandidateDrones(String missionId) {
        return scoringUseCase.scoreCandidateDrones(missionId);
    }

    @Override
    public ScoredDroneCandidateVm getBestCandidate(String missionId) {
        return scoringUseCase.getBestCandidate(missionId);
    }

    @Override
    public ScoredDroneCandidateVm getBestCandidate(Mission mission, List<PlannedLegSpec> legs) {
        return scoringUseCase.getBestCandidate(mission, legs);
    }

    @Override
    public List<ScoredDroneCandidateVm> scoreCandidateDronesForLeg(PlannedLegSpec leg) {
        return scoringUseCase.scoreCandidateDronesForLeg(leg, null);
    }

    @Override
    public List<ScoredDroneCandidateVm> scoreCandidateDronesForLeg(
            PlannedLegSpec leg,
            List<String> requiredCapabilities) {
        return scoringUseCase.scoreCandidateDronesForLeg(leg, requiredCapabilities);
    }

    @Override
    public List<ScoredDroneCandidateVm> scoreDronesForLeg(
            PlannedLegSpec leg,
            List<DroneBriefVm> candidateDrones,
            List<String> requiredCapabilities) {
        return scoringUseCase.scoreDronesForLeg(leg, candidateDrones, requiredCapabilities);
    }

    @Override
    public ScoredDroneCandidateVm getBestCandidateForLeg(PlannedLegSpec leg) {
        return scoringUseCase.getBestCandidateForLeg(leg);
    }
}
