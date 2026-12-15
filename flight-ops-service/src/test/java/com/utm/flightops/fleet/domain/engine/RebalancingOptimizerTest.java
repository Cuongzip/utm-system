package com.utm.flightops.fleet.domain.engine;

import com.utm.flightops.fleet.domain.engine.RebalancingOptimizer.CandidateDonorDrone;
import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.HubProfile;
import com.utm.flightops.fleet.domain.model.RebalancingModels.DonorHubSupply;
import com.utm.flightops.fleet.domain.model.RebalancingModels.NeedyHubDemand;
import com.utm.flightops.fleet.domain.model.RebalancingModels.PlannedRebalanceTransfer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: RebalancingOptimizer")
class RebalancingOptimizerTest {

    private final UnifiedDroneScoringEngine scoringEngine = new UnifiedDroneScoringEngine();
    private final RebalancingOptimizer optimizer = new RebalancingOptimizer(scoringEngine);

    @Test
    @DisplayName("solveOptimalTransfers matches closest donor to starved hub with minimum global ferry distance")
    void solveOptimalTransfers_minimizesGlobalFerryCost() {
        HubProfile donorEast = new HubProfile("d-east", "Donor East", "ACTIVE", 10.77, 106.70, 10);
        HubProfile donorWest = new HubProfile("d-west", "Donor West", "ACTIVE", 10.77, 106.72, 10);
        HubProfile needyNear = new HubProfile("n-near", "Needy Near", "ACTIVE", 10.77, 106.71, 10);
        HubProfile needyFar = new HubProfile("n-far", "Needy Far", "ACTIVE", 10.77, 106.78, 10);

        DroneCandidateProfile d1 = new DroneCandidateProfile("dr-1", "VN-1", "available", "d-east", "d-east", 5.0, 30000.0, 95.0, 10.0, List.of(), null);
        DroneCandidateProfile d2 = new DroneCandidateProfile("dr-2", "VN-2", "available", "d-west", "d-west", 5.0, 30000.0, 95.0, 15.0, List.of(), null);

        List<DonorHubSupply> donors = List.of(
                new DonorHubSupply(donorEast, 3, List.of(d1), 1),
                new DonorHubSupply(donorWest, 3, List.of(d2), 1));
        List<NeedyHubDemand> needy = List.of(
                new NeedyHubDemand(needyNear, 0, 0, 2),
                new NeedyHubDemand(needyFar, 0, 0, 2));
        double[][] distMatrix = optimizer.buildDistanceMatrix(donors, needy);
        List<CandidateDonorDrone> cands = List.of(
                new CandidateDonorDrone(0, d1, optimizer.computeUsableRangeMeters(d1)),
                new CandidateDonorDrone(1, d2, optimizer.computeUsableRangeMeters(d2)));

        List<PlannedRebalanceTransfer> transfers = optimizer.solveOptimalTransfers(
                donors, needy, cands, distMatrix, Map.of("dr-1", 95.0, "dr-2", 95.0), 70.0, 2);

        assertThat(transfers).hasSize(2);
        assertThat(transfers).anySatisfy(t -> {
            assertThat(t.donorIndex()).isEqualTo(0);
            assertThat(t.needyIndex()).isEqualTo(0);
            assertThat(t.droneId()).isEqualTo("dr-1");
        });
        assertThat(transfers).anySatisfy(t -> {
            assertThat(t.donorIndex()).isEqualTo(1);
            assertThat(t.needyIndex()).isEqualTo(1);
            assertThat(t.droneId()).isEqualTo("dr-2");
        });
    }

    @Test
    @DisplayName("isWithinQuietHours supports both daytime ranges and overnight wrap-around ranges")
    void isWithinQuietHours_handlesDaytimeAndOvernightWindows() {
        assertThat(optimizer.isWithinQuietHours(22, 6, 23)).isTrue();
        assertThat(optimizer.isWithinQuietHours(22, 6, 3)).isTrue();
        assertThat(optimizer.isWithinQuietHours(22, 6, 12)).isFalse();
        assertThat(optimizer.isWithinQuietHours(2, 5, 3)).isTrue();
        assertThat(optimizer.isWithinQuietHours(2, 5, 6)).isFalse();
    }

    @Test
    @DisplayName("solveOptimalTransfers handles null battery map and null drone id without throwing")
    void solveOptimalTransfers_nullBatteryMapOrNullDroneId_usesFallbackBatteryWithoutNpe() {
        HubProfile donor = new HubProfile("d-1", "Donor Hub", "ACTIVE", 10.77, 106.70, 10);
        HubProfile needy = new HubProfile("n-1", "Needy Hub", "ACTIVE", 10.77, 106.71, 10);
        DroneCandidateProfile droneWithNullId = new DroneCandidateProfile(
                null, "VN-NULL", "available", "d-1", "d-1", 5.0, 30000.0, 95.0, 10.0, List.of(), null);

        List<DonorHubSupply> donors = List.of(new DonorHubSupply(donor, 3, List.of(droneWithNullId), 1));
        List<NeedyHubDemand> needyList = List.of(new NeedyHubDemand(needy, 0, 0, 1));
        double[][] distMatrix = optimizer.buildDistanceMatrix(donors, needyList);
        List<CandidateDonorDrone> cands = List.of(
                new CandidateDonorDrone(0, droneWithNullId, optimizer.computeUsableRangeMeters(droneWithNullId)));

        List<PlannedRebalanceTransfer> nullMapResult = optimizer.solveOptimalTransfers(
                donors, needyList, cands, distMatrix, null, 40.0, 1);
        List<PlannedRebalanceTransfer> nullIdResult = optimizer.solveOptimalTransfers(
                donors, needyList, cands, distMatrix, Map.of("other-drone", 95.0), 40.0, 1);
        List<PlannedRebalanceTransfer> belowThresholdResult = optimizer.solveOptimalTransfers(
                donors, needyList, cands, distMatrix, null, 70.0, 1);

        assertThat(nullMapResult).hasSize(1);
        assertThat(nullIdResult).hasSize(1);
        assertThat(belowThresholdResult).isEmpty();
    }
}
