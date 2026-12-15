package com.utm.flightops.fleet.application;

import com.utm.flightops.fleet.api.DroneScoringCandidateInput;
import com.utm.flightops.fleet.api.DroneScoringPort;
import com.utm.flightops.fleet.api.LegEnergySpecInput;
import com.utm.flightops.fleet.api.MissionCandidateScoringCommand;
import com.utm.flightops.fleet.api.ScoredCandidateOutput;
import com.utm.flightops.fleet.api.SingleLegScoringCommand;
import com.utm.flightops.fleet.api.viewmodel.config.ScoringWeightsVm;
import com.utm.flightops.fleet.domain.engine.UnifiedMissionLegScoringEngine;
import com.utm.flightops.fleet.domain.model.MissionLegScoringModels.CandidateDrone;
import com.utm.flightops.fleet.domain.model.MissionLegScoringModels.LegScoreResult;
import com.utm.flightops.fleet.domain.model.MissionLegScoringModels.LegSpec;
import com.utm.flightops.fleet.domain.model.ScoringWeights;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class DroneScoringPortAdapter implements DroneScoringPort {

    private final UnifiedMissionLegScoringEngine missionLegScoringEngine;

    public DroneScoringPortAdapter(UnifiedMissionLegScoringEngine missionLegScoringEngine) {
        this.missionLegScoringEngine = missionLegScoringEngine;
    }

    public static DroneScoringPortAdapter createDefault() {
        return new DroneScoringPortAdapter(new UnifiedMissionLegScoringEngine());
    }

    @Override
    public List<ScoredCandidateOutput> scoreCandidatesForMission(MissionCandidateScoringCommand command) {
        if (command == null || command.candidates() == null || command.candidates().isEmpty()) {
            return List.of();
        }
        List<LegSpec> legs = command.legs() != null
                ? command.legs().stream().map(DroneScoringPortAdapter::toLegSpec).toList()
                : List.of();
        List<CandidateDrone> candidates = command.candidates().stream()
                .map(DroneScoringPortAdapter::toCandidate)
                .toList();
        return missionLegScoringEngine.scoreForMission(
                        command.departureHubId(),
                        command.missionPayloadKg(),
                        legs,
                        candidates,
                        command.requiredCapabilities(),
                        ScoringWeights.balancedDefault())
                .stream()
                .map(DroneScoringPortAdapter::toOutput)
                .toList();
    }

    @Override
    public List<ScoredCandidateOutput> scoreCandidatesForLeg(SingleLegScoringCommand command) {
        if (command == null || command.leg() == null
                || command.candidates() == null || command.candidates().isEmpty()) {
            return List.of();
        }
        List<CandidateDrone> candidates = command.candidates().stream()
                .map(DroneScoringPortAdapter::toCandidate)
                .toList();
        return missionLegScoringEngine.scoreForSingleLeg(
                        toLegSpec(command.leg()),
                        candidates,
                        command.requiredCapabilities(),
                        ScoringWeights.balancedDefault())
                .stream()
                .map(DroneScoringPortAdapter::toOutput)
                .toList();
    }

    @Override
    public ScoringWeightsVm defaultScoringWeights() {
        return ScoringWeightsVm.balancedDefault();
    }

    private static LegSpec toLegSpec(LegEnergySpecInput input) {
        return new LegSpec(
                input.legIndex(),
                input.departureHubId(),
                input.arrivalHubId(),
                input.distanceMeters(),
                input.totalHoverSeconds(),
                input.payloadWeightKg(),
                input.resetsBatteryAfterLeg());
    }

    private static CandidateDrone toCandidate(DroneScoringCandidateInput input) {
        return new CandidateDrone(
                input.id(),
                input.registrationNumber(),
                input.manufacturer(),
                input.model(),
                input.homeHubId(),
                input.currentHubId(),
                input.batteryCapacityWh(),
                input.currentBatteryPct(),
                input.maxPayloadKg(),
                input.hoverPowerW(),
                input.cruisePowerW(),
                input.cruiseSpeedMs(),
                input.batteryHealthPct(),
                input.totalFlightHours(),
                input.capabilities());
    }

    private static ScoredCandidateOutput toOutput(LegScoreResult result) {
        return new ScoredCandidateOutput(
                result.droneId(),
                result.registrationNumber(),
                result.manufacturer(),
                result.model(),
                result.maxPayloadKg(),
                result.batteryCapacityWh(),
                result.estimatedEnergyWh(),
                result.estimatedRemainingBatteryPct(),
                result.eligible(),
                result.ineligibilityReason(),
                result.ineligibilityCode(),
                result.ineligibilityParams(),
                result.finalScore());
    }
}
