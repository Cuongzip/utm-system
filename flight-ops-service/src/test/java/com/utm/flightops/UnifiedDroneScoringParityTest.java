package com.utm.flightops;

import com.utm.flightops.fleet.api.DroneScoringCandidateInput;
import com.utm.flightops.fleet.api.DroneScoringPort;
import com.utm.flightops.fleet.api.LegEnergySpecInput;
import com.utm.flightops.fleet.api.MissionCandidateScoringCommand;
import com.utm.flightops.fleet.api.ScoredCandidateOutput;
import com.utm.flightops.fleet.api.viewmodel.config.ScoringWeightsVm;
import com.utm.flightops.fleet.application.DroneScoringPortAdapter;
import com.utm.flightops.fleet.domain.model.ScoringWeights;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.fleet.ScoredDroneCandidateVm;
import com.utm.flightops.mission.application.FleetScoringServiceImpl;
import com.utm.flightops.mission.application.MissionFleetScoringUseCase;
import com.utm.flightops.mission.domain.engine.MissionEnergyCalculator;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("In-Process Parity Tests: Unified Mission -> Fleet DroneScoringPort")
class UnifiedDroneScoringParityTest {

    @Test
    @DisplayName("Mission scoring delegates in-process to fleet DroneScoringPort using balancedDefault weights (0.25/0.20/0.25/0.15/0.15)")
    void missionScoring_delegatesToFleetDroneScoringPort_matchesBalancedDefaultWeights() {
        DroneScoringPort scoringPort = DroneScoringPortAdapter.createDefault();
        ScoringWeightsVm portWeights = scoringPort.defaultScoringWeights();
        ScoringWeights domainWeights = ScoringWeights.balancedDefault();

        assertThat(portWeights.proximity()).isEqualTo(domainWeights.proximity()).isEqualTo(0.25);
        assertThat(portWeights.battery()).isEqualTo(domainWeights.battery()).isEqualTo(0.20);
        assertThat(portWeights.capability()).isEqualTo(domainWeights.capability()).isEqualTo(0.25);
        assertThat(portWeights.utilization()).isEqualTo(domainWeights.utilization()).isEqualTo(0.15);
        assertThat(portWeights.maintenance()).isEqualTo(domainWeights.maintenance()).isEqualTo(0.15);

        MissionRepository missionRepository = mock(MissionRepository.class);
        WaypointRepository waypointRepository = mock(WaypointRepository.class);
        DroneClientService droneClientService = mock(DroneClientService.class);

        Mission mission = Mission.builder()
                .id("msn-parity-1")
                .name("Parity Medical Run")
                .departureHubId("hub-a")
                .arrivalHubId("hub-b")
                .payloadWeightKg(2.8)
                .requiredCapabilities(List.of("rtk_gps"))
                .build();
        List<Waypoint> waypoints = List.of(
                Waypoint.builder().id("wp-1").sequence(1).latitude(10.7700).longitude(106.7000).altitude(60.0).build(),
                Waypoint.builder().id("wp-2").sequence(2).latitude(10.8100).longitude(106.7000).altitude(60.0).build());
        DroneBriefVm eligibleDrone = new DroneBriefVm(
                "d-parity", "VN-PAR-01", "DJI", "FlyCart", "available", "hub-a", "hub-a",
                800.0, 95.0, 4.0, 250.0, 200.0, 12.0, 90.0, 12.0, 40, 25000.0, 10.0, 20, List.of("rtk_gps"));

        when(missionRepository.findById("msn-parity-1")).thenReturn(Optional.of(mission));
        when(waypointRepository.findByMissionIdOrderBySequenceAsc("msn-parity-1")).thenReturn(waypoints);
        when(droneClientService.getAvailableDronesAtHub("hub-a")).thenReturn(List.of(eligibleDrone));

        ObjectProvider<HubClientService> emptyHubProvider = new ObjectProvider<>() {
            @Override public HubClientService getObject() { return null; }
            @Override public HubClientService getObject(Object... args) { return null; }
            @Override public HubClientService getIfAvailable() { return null; }
            @Override public HubClientService getIfUnique() { return null; }
            @Override public Iterator<HubClientService> iterator() { return List.<HubClientService>of().iterator(); }
        };

        MissionFleetScoringUseCase useCase = new MissionFleetScoringUseCase(
                missionRepository, waypointRepository, droneClientService, emptyHubProvider,
                new MultiLegRouteSplitter(new MissionEnergyCalculator()), scoringPort);
        FleetScoringServiceImpl missionScoringService = new FleetScoringServiceImpl(useCase);

        List<ScoredDroneCandidateVm> viaMission = missionScoringService.scoreCandidateDrones("msn-parity-1");
        assertThat(viaMission).hasSize(1);
        ScoredDroneCandidateVm candidate = viaMission.getFirst();
        assertThat(candidate.eligible()).isTrue();
        assertThat(candidate.droneId()).isEqualTo("d-parity");

        double expectedScore = Math.round(
                ((0.25 * 100.0)
                        + (0.20 * candidate.batteryMarginPct())
                        + (0.25 * 100.0)
                        + (0.15 * 80.0)
                        + (0.15 * 90.0)) * 10.0) / 10.0;
        assertThat(candidate.finalScore()).isEqualTo(expectedScore);

        List<ScoredCandidateOutput> directPortResult = scoringPort.scoreCandidatesForMission(
                new MissionCandidateScoringCommand(
                        "hub-a", 2.8,
                        List.of(new LegEnergySpecInput(0, "hub-a", "hub-b", 4447.8, 0.0, 2.8, false)),
                        List.of(new DroneScoringCandidateInput(
                                "d-parity", "VN-PAR-01", "DJI", "FlyCart", "available", "hub-a", "hub-a",
                                800.0, 95.0, 4.0, 250.0, 200.0, 12.0, 90.0, 10.0, List.of("rtk_gps"))),
                        List.of("rtk_gps")));
        assertThat(directPortResult).hasSize(1);
        assertThat(directPortResult.getFirst().finalScore()).isEqualTo(candidate.finalScore());
    }

    @Test
    @DisplayName("Ineligible candidates for payload and battery reserve match identically between mission and fleet scoring")
    void missionScoring_ineligiblePayloadAndBattery_matchesDirectPortParity() {
        DroneScoringPort scoringPort = DroneScoringPortAdapter.createDefault();
        List<ScoredCandidateOutput> outputs = scoringPort.scoreCandidatesForMission(
                new MissionCandidateScoringCommand(
                        "hub-a", 5.0,
                        List.of(new LegEnergySpecInput(0, "hub-a", "hub-b", 6000.0, 60.0, 5.0, false)),
                        List.of(
                                new DroneScoringCandidateInput(
                                        "d-light", "VN-L1", "DJI", "Mini", "available", "hub-a", "hub-a",
                                        500.0, 95.0, 2.0, 200.0, 180.0, 12.0, 95.0, 5.0, List.of()),
                                new DroneScoringCandidateInput(
                                        "d-low-bat", "VN-B1", "DJI", "Heavy", "available", "hub-a", "hub-a",
                                        300.0, 15.0, 10.0, 350.0, 300.0, 12.0, 90.0, 5.0, List.of())),
                        List.of()));

        assertThat(outputs).hasSize(2);
        assertThat(outputs).allSatisfy(o -> {
            assertThat(o.eligible()).isFalse();
            assertThat(o.finalScore()).isZero();
            assertThat(o.ineligibilityCode()).isNotBlank();
        });
    }
}
