package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.fleet.api.DroneScoringCandidateInput;
import com.utm.flightops.fleet.api.DroneScoringPort;
import com.utm.flightops.fleet.api.LegEnergySpecInput;
import com.utm.flightops.fleet.api.MissionCandidateScoringCommand;
import com.utm.flightops.fleet.api.ScoredCandidateOutput;
import com.utm.flightops.fleet.api.SingleLegScoringCommand;
import com.utm.flightops.fleet.application.DroneScoringPortAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: Unified Mission Scoring Policy via DroneScoringPort")
class MissionScoringPolicyTest {

    private final DroneScoringPort droneScoringPort = DroneScoringPortAdapter.createDefault();

    @Test
    @DisplayName("scoreForMission rejects underpowered or missing-capability drones and ranks eligible drones descending")
    void scoreForMission_filtersIneligibleAndRanksDescending() {
        LegEnergySpecInput leg = new LegEnergySpecInput(0, "hub-a", "hub-b", 6000.0, 30.0, 2.5, false);
        DroneScoringCandidateInput underPayload = new DroneScoringCandidateInput(
                "d-small", "VN-S1", "DJI", "Mini", "available", "hub-a", "hub-a",
                500.0, 100.0, 1.0, 250.0, 200.0, 12.0, 100.0, 10.0, List.of("rtk_gps"));
        DroneScoringCandidateInput missingCap = new DroneScoringCandidateInput(
                "d-nocap", "VN-N1", "DJI", "M350", "available", "hub-a", "hub-a",
                800.0, 100.0, 5.0, 250.0, 200.0, 12.0, 100.0, 20.0, List.of());
        DroneScoringCandidateInput fitHeavy = new DroneScoringCandidateInput(
                "d-fit", "VN-F1", "DJI", "FlyCart", "available", "hub-a", "hub-a",
                900.0, 95.0, 4.0, 250.0, 200.0, 12.0, 98.0, 5.0, List.of("rtk_gps"));

        List<ScoredCandidateOutput> scores = droneScoringPort.scoreCandidatesForMission(
                new MissionCandidateScoringCommand(
                        "hub-a", 2.5, List.of(leg), List.of(underPayload, missingCap, fitHeavy), List.of("rtk_gps")));

        assertThat(scores).hasSize(3);
        assertThat(scores.getFirst().droneId()).isEqualTo("d-fit");
        assertThat(scores.getFirst().eligible()).isTrue();
        assertThat(scores.getFirst().finalScore()).isGreaterThan(0.0);
        assertThat(scores.stream().filter(s -> s.droneId().equals("d-small")).findFirst().orElseThrow()
                .ineligibilityCode()).isEqualTo("MISSION_INELIGIBLE_PAYLOAD");
        assertThat(scores.stream().filter(s -> s.droneId().equals("d-nocap")).findFirst().orElseThrow()
                .ineligibilityCode()).isEqualTo("MISSION_INELIGIBLE_CAPABILITIES");
    }

    @Test
    @DisplayName("scoreForSingleLeg evaluates single-leg energy budget with 20% reserve")
    void scoreForSingleLeg_rejectsLowBatteryDrone() {
        LegEnergySpecInput longLeg = new LegEnergySpecInput(0, "hub-a", "hub-b", 15000.0, 60.0, 2.0, false);
        DroneScoringCandidateInput lowBattery = new DroneScoringCandidateInput(
                "d-low", "VN-L1", "Custom", "Light", "available", "hub-a", "hub-a",
                80.0, 50.0, 4.0, 250.0, 200.0, 12.0, 100.0, 10.0, List.of());

        List<ScoredCandidateOutput> scores = droneScoringPort.scoreCandidatesForLeg(
                new SingleLegScoringCommand(longLeg, List.of(lowBattery), List.of()));

        assertThat(scores).hasSize(1);
        assertThat(scores.getFirst().eligible()).isFalse();
        assertThat(scores.getFirst().ineligibilityCode()).isEqualTo("MISSION_INELIGIBLE_BATTERY");
    }
}
