package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.MissionLegDomain;
import com.utm.flightops.mission.domain.model.StopoverType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: RelayAssignmentOptimizer")
class RelayAssignmentOptimizerTest {

    private final RelayAssignmentOptimizer optimizer = new RelayAssignmentOptimizer(new MissionEnergyCalculator());

    @Test
    @DisplayName("solveRelayMcmfWithValidation assigns non-conflicting drones avoiding greedy starvation")
    void solveRelayMcmfWithValidation_avoidsGreedyStarvation() {
        MissionLegDomain leg0 = new MissionLegDomain(
                0, "hub-a", "hub-a", StopoverType.PAYLOAD_PICKUP, 5, 1.0, 5000.0, 0.0, 30.0, List.of());
        MissionLegDomain leg1 = new MissionLegDomain(
                1, "hub-a", "hub-b", StopoverType.NONE, 0, 4.0, 6000.0, 0.0, 40.0, List.of());
        DroneEnergyProfile heavy = new DroneEnergyProfile(
                "d-heavy", "VN-H1", "DJI", "FlyCart", "available", "hub-a", "hub-a",
                400.0, 90.0, 5.0, 250.0, 200.0, 15.0, 100.0, 12.0, 35, 25000.0, 8.0, 20, 10.0, List.of());
        DroneEnergyProfile light = new DroneEnergyProfile(
                "d-light", "VN-L1", "DJI", "M30", "available", "hub-a", "hub-a",
                400.0, 100.0, 2.0, 250.0, 200.0, 15.0, 100.0, 12.0, 35, 25000.0, 4.0, 20, 5.0, List.of());

        ZonedDateTime t0 = ZonedDateTime.now();
        int[] assigned = optimizer.solveRelayMcmfWithValidation(
                List.of(leg0, leg1),
                Map.of(),
                List.of("d-heavy", "d-light"),
                Map.of("d-heavy", heavy, "d-light", light),
                Map.of(),
                Set.of(),
                List.of(Map.of(0, 9500L, 1, 8500L), Map.of(0, 9000L)),
                new ZonedDateTime[] { t0, t0.plusMinutes(20) },
                new ZonedDateTime[] { t0.plusMinutes(15), t0.plusMinutes(35) });

        assertThat(assigned).containsExactly(1, 0);
    }

    @Test
    @DisplayName("solveRelayMcmfWithValidation rejects depleted chain across uncharged stopover")
    void solveRelayMcmfWithValidation_rejectsDepletedUnchargedChain() {
        MissionLegDomain leg0 = new MissionLegDomain(
                0, "hub-a", "hub-b", StopoverType.PAYLOAD_DROPOFF, 5, 2.0, 11000.0, 0.0, 75.0, List.of());
        MissionLegDomain leg1 = new MissionLegDomain(
                1, "hub-b", "hub-c", StopoverType.NONE, 0, 2.0, 11000.0, 0.0, 75.0, List.of());
        DroneEnergyProfile small = new DroneEnergyProfile(
                "d-small", "VN-SM", "DJI", "Mini", "available", "hub-a", "hub-a",
                130.0, 100.0, 5.0, 250.0, 200.0, 12.0, 100.0, 12.0, 25, 15000.0, 3.0, 15, 5.0, List.of());

        ZonedDateTime t0 = ZonedDateTime.now();
        int[] assigned = optimizer.solveRelayMcmfWithValidation(
                List.of(leg0, leg1),
                Map.of(),
                List.of("d-small"),
                Map.of("d-small", small),
                Map.of(),
                Set.of(),
                List.of(Map.of(0, 8000L), Map.of()),
                new ZonedDateTime[] { t0, t0.plusMinutes(25) },
                new ZonedDateTime[] { t0.plusMinutes(20), t0.plusMinutes(45) });

        assertThat(assigned).isNull();
    }
}
