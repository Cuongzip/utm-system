package com.utm.flightops.fleet.api;

import com.utm.flightops.fleet.api.viewmodel.config.ScoringWeightsVm;

import java.util.List;

public interface DroneScoringPort {

    List<ScoredCandidateOutput> scoreCandidatesForMission(MissionCandidateScoringCommand command);

    List<ScoredCandidateOutput> scoreCandidatesForLeg(SingleLegScoringCommand command);

    ScoringWeightsVm defaultScoringWeights();
}
