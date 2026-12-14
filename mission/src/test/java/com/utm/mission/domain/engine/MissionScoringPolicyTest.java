package com.utm.mission.domain.engine;

import com.utm.mission.domain.model.DroneEnergyProfile;
import com.utm.mission.domain.model.MissionDroneScore;
import com.utm.mission.domain.model.MissionLegDomain;
import com.utm.mission.domain.model.StopoverType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: MissionScoringPolicy")
class MissionScoringPolicyTest {

    private final MissionEnergyCalculator energyCalculator = new MissionEnergyCalculator();
    private final MissionScoringPolicy scoringPolicy = new MissionScoringPolicy(energyCalculator);

    @Test
    @DisplayName("scoreForMission rejects underpowered or missing-capability drones and ranks eligible drones descending")
    void scoreForMission_filtersIneligibleAndRanksDescending() {
        MissionLegDomain leg = new MissionLegDomain(
                0, "hub-a", "hub-b", StopoverType.NONE, 0, 2.5, 6000.0, 30.0, 40.0, List.of());
        DroneEnergyProfile underPayload = new DroneEnergyProfile(
                "d-small", "VN-S1", "DJI", "Mini", "available", "hub-a", "hub-a",
                500.0, 100.0, 1.0, 250.0, 200.0, 12.0, 100.0, 12.0, 30, 20000.0, 2.0, 30, 10.0, List.of("rtk_gps"));
        DroneEnergyProfile missingCap = new DroneEnergyProfile(
                "d-nocap", "VN-N1", "DJI", "M350", "available", "hub-a", "hub-a",
                800.0, 100.0, 5.0, 250.0, 200.0, 12.0, 100.0, 12.0, 35, 25000.0, 5.0, 30, 20.0, List.of());
        DroneEnergyProfile fitHeavy = new DroneEnergyProfile(
                "d-fit", "VN-F1", "DJI", "FlyCart", "available", "hub-a", "hub-a",
                900.0, 95.0, 4.0, 250.0, 200.0, 12.0, 98.0, 12.0, 40, 30000.0, 6.0, 30, 5.0, List.of("rtk_gps"));

        List<MissionDroneScore> scores = scoringPolicy.scoreForMission(
                "hub-a", 2.5, List.of(leg), List.of(underPayload, missingCap, fitHeavy), List.of("rtk_gps"));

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
        MissionLegDomain longLeg = new MissionLegDomain(
                0, "hub-a", "hub-b", StopoverType.NONE, 0, 2.0, 15000.0, 60.0, 120.0, List.of());
        DroneEnergyProfile lowBattery = new DroneEnergyProfile(
                "d-low", "VN-L1", "Custom", "Light", "available", "hub-a", "hub-a",
                80.0, 50.0, 4.0, 250.0, 200.0, 12.0, 100.0, 12.0, 20, 15000.0, 2.0, 20, 10.0, List.of());

        List<MissionDroneScore> scores = scoringPolicy.scoreForSingleLeg(longLeg, List.of(lowBattery), List.of());

        assertThat(scores).hasSize(1);
        assertThat(scores.getFirst().eligible()).isFalse();
        assertThat(scores.getFirst().ineligibilityCode()).isEqualTo("MISSION_INELIGIBLE_BATTERY");
    }
}
