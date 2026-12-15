package com.utm.flightops.fleet.application;

import com.utm.commonlibrary.exception.AccessDeniedException;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.fleet.infrastructure.mapper.FleetMapper;
import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetAssignment;
import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetConfiguration;
import com.utm.flightops.fleet.infrastructure.persistence.entity.RebalancingTask;
import com.utm.flightops.fleet.domain.model.AssignmentStatus;
import com.utm.flightops.fleet.domain.model.RebalancingStatus;
import com.utm.flightops.fleet.infrastructure.persistence.repository.FleetAssignmentRepository;
import com.utm.flightops.fleet.infrastructure.persistence.repository.FleetConfigurationRepository;
import com.utm.flightops.fleet.infrastructure.persistence.repository.RebalancingTaskRepository;
import com.utm.flightops.fleet.infrastructure.client.FleetInteropClientService;
import com.utm.flightops.fleet.api.viewmodel.assignment.AssignDronePostVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.AssignmentResultVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.FleetAssignmentVm;
import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.HubClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.MissionClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.TelemetryClientVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigPutVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetThresholdsVm;
import com.utm.flightops.fleet.api.viewmodel.config.ScoringWeightsVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.RebalancingRecommendationVm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.i18n.LocaleContextHolder;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: FleetServiceImpl & ScoringEngineService")
class FleetServiceImplTest {

    @Mock
    private FleetConfigurationRepository configRepository;

    @Mock
    private FleetAssignmentRepository assignmentRepository;

    @Mock
    private RebalancingTaskRepository rebalancingRepository;

    @Mock
    private FleetInteropClientService interopClient;

    private FleetServiceImpl fleetService;

    private FleetConfiguration balancedConfig;

    @BeforeEach
    void setUp() {
        FleetMapper mapper = Mappers.getMapper(FleetMapper.class);
        fleetService = FleetServiceTestAssembler.assemble(
                configRepository, assignmentRepository, rebalancingRepository, interopClient, mapper);

        balancedConfig = FleetConfiguration.builder()
                .id("cfg-balanced")
                .name("Balanced Mode")
                .weights(ScoringWeightsVm.balancedDefault())
                .thresholds(FleetThresholdsVm.balancedDefault())
                .isPreset(true)
                .isActive(true)
                .build();
    }

    @Test
    @DisplayName("assignDrone - scores multi-factor candidates and selects highest-scoring drone at departure hub")
    void assignDrone_selectsOptimalDroneAndSavesPendingAssignment() {
        HubClientVm hubA = new HubClientVm("hub-a", "HUB-A", "Saigon Central Hub", "ACTIVE", 10.7769, 106.7009, 10);
        HubClientVm hubB = new HubClientVm("hub-b", "HUB-B", "Thu Duc Hub", "ACTIVE", 10.8500, 106.7700, 10);

        DroneClientVm bestDrone = new DroneClientVm(
                "drone-best", "VN-DRN-01", "Matrice 350", "DJI", "available",
                "hub-a", "hub-a", 5.0, 25000.0, 96.0, 40.0,
                List.of("payload_release", "bvlos"), ZonedDateTime.now().plusDays(45));

        DroneClientVm remoteDrone = new DroneClientVm(
                "drone-remote", "VN-DRN-02", "Matrice 350", "DJI", "available",
                "hub-b", "hub-b", 5.0, 25000.0, 90.0, 180.0,
                List.of("payload_release", "bvlos"), ZonedDateTime.now().plusDays(10));

        MissionClientVm mission = new MissionClientVm(
                "msn-1", "MSN-001", "Urgent Delivery", "draft", "hub-a", "hub-b",
                null, 1.5, 8500.0, 600, List.of("payload_release"), null, ZonedDateTime.now());

        when(interopClient.getMissionById("msn-1")).thenReturn(Optional.of(mission));
        when(interopClient.getHubById("hub-a")).thenReturn(Optional.of(hubA));
        when(configRepository.findFirstByIsActiveTrue()).thenReturn(Optional.of(balancedConfig));
        when(interopClient.getAllDrones(null)).thenReturn(List.of(bestDrone, remoteDrone));
        when(interopClient.getMissionsByStatus("executing")).thenReturn(List.of());
        when(interopClient.getMissionsByStatus("scheduled")).thenReturn(List.of());
        when(interopClient.getAllHubs()).thenReturn(List.of(hubA, hubB));
        when(interopClient.getLatestBatteryLevel("drone-best")).thenReturn(Optional.of(95.0));
        when(interopClient.getLatestBatteryLevel("drone-remote")).thenReturn(Optional.of(85.0));
        when(assignmentRepository.save(any(FleetAssignment.class))).thenAnswer(inv -> {
            FleetAssignment a = inv.getArgument(0);
            a.setId("assign-1");
            return a;
        });

        AssignmentResultVm result = fleetService.assignDrone(new AssignDronePostVm("msn-1", null));

        assertThat(result.success()).isTrue();
        assertThat(result.selectedDrone().id()).isEqualTo("drone-best");
        assertThat(result.assignment().finalScore()).isGreaterThan(85.0);
        assertThat(result.alternatives()).hasSize(1);
        assertThat(result.alternatives().get(0).droneId()).isEqualTo("drone-remote");
    }

    @Test
    @DisplayName("acceptAssignment - transitions assignment to ACCEPTED and updates drone & mission")
    void acceptAssignment_updatesDroneAndMission() {
        FleetAssignment pending = FleetAssignment.builder()
                .id("assign-1")
                .missionId("msn-1")
                .droneId("drone-best")
                .status(AssignmentStatus.PENDING)
                .finalScore(92.5)
                .build();
        when(assignmentRepository.findById("assign-1")).thenReturn(Optional.of(pending));
        when(assignmentRepository.save(pending)).thenReturn(pending);

        FleetAssignmentVm accepted = fleetService.acceptAssignment("assign-1");

        assertThat(accepted.status()).isEqualTo("accepted");
        verify(interopClient).updateDroneStatus("drone-best", "standby");
        verify(interopClient).updateMissionDrone("msn-1", "drone-best");
    }

    @Test
    @DisplayName("analyzeRebalancingNeeds - recommends transferring drone from surplus donor hub to shortage hub")
    void analyzeRebalancingNeeds_recommendsDonorToShortageTransfer() {
        HubClientVm donorHub = new HubClientVm("hub-donor", "HUB-D", "Donor Hub", "ACTIVE", 10.77, 106.70, 10);
        HubClientVm needyHub = new HubClientVm("hub-needy", "HUB-N", "Shortage Hub", "ACTIVE", 10.80, 106.75, 10);

        List<DroneClientVm> drones = List.of(
                new DroneClientVm("d1", "VN-1", "M350", "DJI", "available", "hub-donor", "hub-donor", 5.0, 20000.0, 95.0, 20.0, List.of(), null),
                new DroneClientVm("d2", "VN-2", "M350", "DJI", "available", "hub-donor", "hub-donor", 5.0, 20000.0, 95.0, 50.0, List.of(), null),
                new DroneClientVm("d3", "VN-3", "M350", "DJI", "available", "hub-donor", "hub-donor", 5.0, 20000.0, 95.0, 80.0, List.of(), null)
        );

        when(configRepository.findFirstByIsActiveTrue()).thenReturn(Optional.of(balancedConfig));
        when(rebalancingRepository.countByStatus(RebalancingStatus.IN_PROGRESS)).thenReturn(0L);
        when(interopClient.getAllDrones(null)).thenReturn(drones);
        when(interopClient.getAllHubs()).thenReturn(List.of(donorHub, needyHub));
        when(interopClient.getLatestBatteryLevel("d1")).thenReturn(Optional.of(92.0));

        LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
        try {
            List<RebalancingRecommendationVm> recs = fleetService.analyzeRebalancingNeeds();

            assertThat(recs).hasSize(1);
            assertThat(recs.get(0).sourceHub().hubId()).isEqualTo("hub-donor");
            assertThat(recs.get(0).targetHub().hubId()).isEqualTo("hub-needy");
            assertThat(recs.get(0).recommendedDrone().id()).isEqualTo("d1");
            assertThat(recs.get(0).priority()).isEqualTo(100);
            assertThat(recs.get(0).reason()).contains("Shortage Hub").contains("available drones");
            assertThat(recs.get(0).reasonMessage()).isNotNull();
            assertThat(recs.get(0).reasonMessage().code()).isEqualTo("FLEET_REBALANCE_LOW_DRONES");
            assertThat(recs.get(0).reasonMessage().params())
                    .containsEntry("hubName", "Shortage Hub")
                    .containsEntry("availableDrones", 0)
                    .containsEntry("minDrones", 2);
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    @DisplayName("updateConfig - blocks modifying preset configurations with AccessDeniedException")
    void updateConfig_whenPreset_throwsAccessDenied() {
        when(configRepository.findById("cfg-balanced")).thenReturn(Optional.of(balancedConfig));

        assertThatThrownBy(() -> fleetService.updateConfig("cfg-balanced",
                new FleetConfigPutVm("Modified", null, null, null)))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("handleFlightLifecycleEvent - auto-completes IN_PROGRESS rebalancing task on FLIGHT_COMPLETED")
    void handleFlightLifecycleEvent_autoCompletesRebalancingTask() {
        RebalancingTask inProgress = RebalancingTask.builder()
                .id("reb-1")
                .sourceHubId("hub-donor")
                .targetHubId("hub-needy")
                .droneId("d1")
                .repositioningFlightId("flt-reposition-1")
                .status(RebalancingStatus.IN_PROGRESS)
                .priority(100)
                .build();

        when(rebalancingRepository.findFirstByRepositioningFlightIdAndStatus("flt-reposition-1", RebalancingStatus.IN_PROGRESS))
                .thenReturn(Optional.of(inProgress));
        when(rebalancingRepository.findById("reb-1")).thenReturn(Optional.of(inProgress));
        when(rebalancingRepository.save(inProgress)).thenReturn(inProgress);

        FlightLifecycleEvent completedEvent = new FlightLifecycleEvent(
                FlightLifecycleEvent.FLIGHT_COMPLETED, "flt-reposition-1", "FLT-001", "msn-rep", null,
                1, 1, "d1", "hub-donor", "hub-needy", "hub-needy", "completed", null, 0.3, null, ZonedDateTime.now());

        fleetService.handleFlightLifecycleEvent(completedEvent);

        assertThat(inProgress.getStatus()).isEqualTo(RebalancingStatus.COMPLETED);
        verify(interopClient).updateDroneHub("d1", "hub-needy");
        verify(interopClient).updateDroneStatus("d1", "available");
    }

    @Test
    @DisplayName("getFleetOverview & analyzeRebalancingNeeds - excludes inactive hubs from active fleet operations")
    void fleetOperations_excludeInactiveHubs() {
        HubClientVm activeHub = new HubClientVm("hub-active", "HUB-A", "Active Vertiport", "ACTIVE", 10.77, 106.70, 10);
        HubClientVm inactiveHub = new HubClientVm("hub-inactive", "HUB-I", "Retired Test Hub", "inactive", 10.80, 106.75, 10);

        List<DroneClientVm> drones = List.of(
                new DroneClientVm("d1", "VN-1", "M350", "DJI", "available", "hub-active", "hub-active", 5.0, 20000.0, 95.0, 20.0, List.of(), null),
                new DroneClientVm("d2", "VN-2", "M350", "DJI", "available", "hub-active", "hub-active", 5.0, 20000.0, 95.0, 30.0, List.of(), null),
                new DroneClientVm("d3", "VN-3", "M350", "DJI", "available", "hub-active", "hub-active", 5.0, 20000.0, 95.0, 40.0, List.of(), null)
        );

        when(interopClient.getAllDrones(null)).thenReturn(drones);
        when(interopClient.getAllHubs()).thenReturn(List.of(activeHub, inactiveHub));
        when(interopClient.getMissionsByStatus("executing")).thenReturn(List.of());
        when(interopClient.getMissionsByStatus("scheduled")).thenReturn(List.of());
        when(configRepository.findFirstByIsActiveTrue()).thenReturn(Optional.of(balancedConfig));
        when(rebalancingRepository.countByStatus(RebalancingStatus.IN_PROGRESS)).thenReturn(0L);

        var overview = fleetService.getFleetOverview();
        List<RebalancingRecommendationVm> recs = fleetService.analyzeRebalancingNeeds();

        assertThat(overview.hubStatuses()).hasSize(1);
        assertThat(overview.hubStatuses().getFirst().hubId()).isEqualTo("hub-active");
        assertThat(recs).isEmpty();
    }

    @Test
    @DisplayName("TelemetryClientVm - deserializes batteryPercentage alias from telemetry service")
    void telemetryClientVm_deserializesBatteryPercentageAlias() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var vm = mapper.readValue("""
                {"droneId":"d1","batteryPercentage":78.5}
                """, TelemetryClientVm.class);
        assertThat(vm.droneId()).isEqualTo("d1");
        assertThat(vm.batteryLevel()).isEqualTo(78.5);
    }

    @Test
    @DisplayName("assignDrone - uses batch active battery levels map and skips per-drone telemetry HTTP calls")
    void assignDrone_whenBatchActiveBatteriesPresent_skipsPerDroneTelemetryCalls() {
        HubClientVm hubA = new HubClientVm("hub-a", "HUB-A", "Saigon Central Hub", "ACTIVE", 10.7769, 106.7009, 10);
        DroneClientVm drone1 = new DroneClientVm(
                "d1", "VN-DRN-01", "Matrice 350", "DJI", "available",
                "hub-a", "hub-a", 5.0, 25000.0, 96.0, 40.0, List.of(), null);
        MissionClientVm mission = new MissionClientVm(
                "msn-batch", "MSN-B1", "Batch Battery Check", "draft", "hub-a", "hub-a",
                null, 1.0, 3000.0, 300, List.of(), null, ZonedDateTime.now());

        when(interopClient.getMissionById("msn-batch")).thenReturn(Optional.of(mission));
        when(interopClient.getHubById("hub-a")).thenReturn(Optional.of(hubA));
        when(configRepository.findFirstByIsActiveTrue()).thenReturn(Optional.of(balancedConfig));
        when(interopClient.getAllDrones(null)).thenReturn(List.of(drone1));
        when(interopClient.getMissionsByStatus("executing")).thenReturn(List.of());
        when(interopClient.getMissionsByStatus("scheduled")).thenReturn(List.of());
        when(interopClient.getAllHubs()).thenReturn(List.of(hubA));
        when(interopClient.getActiveBatteryLevelsByDrone()).thenReturn(java.util.Map.of("d1", 91.0));
        when(assignmentRepository.save(any(FleetAssignment.class))).thenAnswer(inv -> inv.getArgument(0));

        AssignmentResultVm result = fleetService.assignDrone(new AssignDronePostVm("msn-batch", null));

        assertThat(result.success()).isTrue();
        verify(interopClient).getActiveBatteryLevelsByDrone();
        verify(interopClient, never()).getLatestBatteryLevel("d1");
    }

    @Test
    @DisplayName("assignDrone - rejects partial capability match before prefetching battery telemetry")
    void assignDrone_partialCapabilities_marksIneligibleAndSkipsBatteryLookup() {
        HubClientVm hubA = new HubClientVm("hub-a", "HUB-A", "Central Hub", "ACTIVE", 10.7769, 106.7009, 10);
        DroneClientVm partialCapDrone = new DroneClientVm(
                "drone-partial", "VN-DRN-09", "Matrice 350", "DJI", "available",
                "hub-a", "hub-a", 5.0, 25000.0, 96.0, 20.0,
                List.of("payload_release"), ZonedDateTime.now().plusDays(30));
        MissionClientVm mission = new MissionClientVm(
                "msn-cap", "MSN-CAP", "Thermal Delivery", "draft", "hub-a", "hub-a",
                null, 1.0, 4000.0, 400, List.of("payload_release", "thermal_camera"), null, ZonedDateTime.now());

        when(interopClient.getMissionById("msn-cap")).thenReturn(Optional.of(mission));
        when(interopClient.getHubById("hub-a")).thenReturn(Optional.of(hubA));
        when(configRepository.findFirstByIsActiveTrue()).thenReturn(Optional.of(balancedConfig));
        when(interopClient.getAllDrones(null)).thenReturn(List.of(partialCapDrone));
        when(interopClient.getMissionsByStatus("executing")).thenReturn(List.of());
        when(interopClient.getMissionsByStatus("scheduled")).thenReturn(List.of());
        when(interopClient.getAllHubs()).thenReturn(List.of(hubA));

        AssignmentResultVm result = fleetService.assignDrone(new AssignDronePostVm("msn-cap", null));

        assertThat(result.success()).isFalse();
        assertThat(result.selectedDrone()).isNull();
        assertThat(result.alternatives()).hasSize(1);
        assertThat(result.alternatives().get(0).reasonMessage().code()).isEqualTo("FLEET_INELIGIBLE_CAPABILITIES");
        verify(interopClient, never()).getLatestBatteryLevel("drone-partial");
    }

    @Test
    @DisplayName("assignDrone - excludes rebalancing-reserved drones and rejects ferry plus mission exceeding range")
    void assignDrone_rebalancingReservedAndFerryRange_rejectedBeforeTelemetryLookup() {
        HubClientVm hubA = new HubClientVm("hub-a", "HUB-A", "Departure Hub", "ACTIVE", 10.7769, 106.7009, 10);
        HubClientVm hubFar = new HubClientVm("hub-far", "HUB-FAR", "Remote Hub", "ACTIVE", 10.9000, 106.8200, 10);

        DroneClientVm reservedDrone = new DroneClientVm(
                "drone-res", "VN-RES-1", "M350", "DJI", "available",
                "hub-a", "hub-a", 5.0, 25000.0, 98.0, 10.0, List.of(), null);
        DroneClientVm shortRangeRemote = new DroneClientVm(
                "drone-far", "VN-FAR-1", "M350", "DJI", "available",
                "hub-far", "hub-far", 5.0, 22000.0, 98.0, 10.0, List.of(), null);

        MissionClientVm mission = new MissionClientVm(
                "msn-rng", "MSN-RNG", "Long Route", "draft", "hub-a", "hub-far",
                null, 1.0, 10000.0, 900, List.of(), null, ZonedDateTime.now());
        RebalancingTask openTask = RebalancingTask.builder()
                .id("reb-open").sourceHubId("hub-a").targetHubId("hub-far").droneId("drone-res")
                .status(RebalancingStatus.PENDING).build();

        when(interopClient.getMissionById("msn-rng")).thenReturn(Optional.of(mission));
        when(interopClient.getHubById("hub-a")).thenReturn(Optional.of(hubA));
        when(configRepository.findFirstByIsActiveTrue()).thenReturn(Optional.of(balancedConfig));
        when(interopClient.getAllDrones(null)).thenReturn(List.of(reservedDrone, shortRangeRemote));
        when(interopClient.getMissionsByStatus("executing")).thenReturn(List.of());
        when(interopClient.getMissionsByStatus("scheduled")).thenReturn(List.of());
        when(interopClient.getAllHubs()).thenReturn(List.of(hubA, hubFar));
        when(rebalancingRepository.findByStatusOrderByPriorityDescCreatedOnAsc(RebalancingStatus.PENDING))
                .thenReturn(List.of(openTask));

        AssignmentResultVm result = fleetService.assignDrone(new AssignDronePostVm("msn-rng", null));

        assertThat(result.success()).isFalse();
        assertThat(result.alternatives()).hasSize(2);
        assertThat(result.alternatives())
                .extracting(a -> a.reasonMessage().code())
                .containsExactlyInAnyOrder("FLEET_INELIGIBLE_REBALANCING", "FLEET_INELIGIBLE_RANGE");
        verify(interopClient, never()).getLatestBatteryLevel("drone-res");
        verify(interopClient, never()).getLatestBatteryLevel("drone-far");
    }

    @Test
    @DisplayName("ScoringEngineService - does not substitute batteryHealthPct (SOH) for unknown live SoC and includes ferry energy")
    void scoringEngine_unknownLiveSocAndFerryEnergy_enforcesPhysicsReserve() {
        ScoringEngineService engine = ScoringEngineService.createDefault();
        HubClientVm hubA = new HubClientVm("hub-a", "HUB-A", "Departure", "ACTIVE", 10.7700, 106.7000, 10);
        HubClientVm hubB = new HubClientVm("hub-b", "HUB-B", "Remote", "ACTIVE", 10.8600, 106.7900, 10);
        DroneClientVm remoteHealthy = new DroneClientVm(
                "d-soh", "VN-SOH", "M350", "DJI", "available",
                "hub-b", "hub-b", 5.0, 35000.0, 99.0, 10.0, List.of(), null);
        ScoringEngineService.MissionRequirements req = new ScoringEngineService.MissionRequirements(
                "hub-a", 10.7700, 106.7000, 15000.0, 1250, 4.0, List.of());

        ScoringEngineService.ScoredDrone unknownSoc = engine.scoreDrone(
                remoteHealthy, req, ScoringWeightsVm.balancedDefault(),
                java.util.Map.of("hub-a", hubA, "hub-b", hubB), null, 100.0);
        ScoringEngineService.ScoredDrone highLiveSoc = engine.scoreDrone(
                remoteHealthy, req, ScoringWeightsVm.balancedDefault(),
                java.util.Map.of("hub-a", hubA, "hub-b", hubB), 95.0, 100.0);

        assertThat(unknownSoc.eligible()).isFalse();
        assertThat(unknownSoc.ineligibilityMessage().code()).isEqualTo("FLEET_INELIGIBLE_BATTERY");
        assertThat(highLiveSoc.eligible()).isTrue();
        assertThat(highLiveSoc.finalScore()).isGreaterThan(0.0);
    }

    @Test
    @DisplayName("analyzeRebalancingNeeds - Min-Cost Max-Flow covers starved hubs first and minimizes global ferry distance")
    void analyzeRebalancingNeeds_minCostMaxFlow_coversStarvedHubsAndMinimizesGlobalDistance() {
        HubClientVm donorEast = new HubClientVm("hub-d1", "D1", "Donor East", "ACTIVE", 10.7700, 106.7000, 10);
        HubClientVm donorWest = new HubClientVm("hub-d2", "D2", "Donor West", "ACTIVE", 10.7700, 106.7200, 10);
        HubClientVm needyNear = new HubClientVm("hub-n1", "N1", "Starved Near", "ACTIVE", 10.7700, 106.7100, 10);
        HubClientVm needyFar = new HubClientVm("hub-n2", "N2", "Starved Far", "ACTIVE", 10.7700, 106.7800, 10);

        List<DroneClientVm> drones = List.of(
                new DroneClientVm("d1-1", "VN-11", "M350", "DJI", "available", "hub-d1", "hub-d1", 5.0, 30000.0, 95.0, 10.0, List.of(), null),
                new DroneClientVm("d1-2", "VN-12", "M350", "DJI", "available", "hub-d1", "hub-d1", 5.0, 30000.0, 95.0, 20.0, List.of(), null),
                new DroneClientVm("d1-3", "VN-13", "M350", "DJI", "available", "hub-d1", "hub-d1", 5.0, 30000.0, 95.0, 30.0, List.of(), null),
                new DroneClientVm("d2-1", "VN-21", "M350", "DJI", "available", "hub-d2", "hub-d2", 5.0, 30000.0, 95.0, 15.0, List.of(), null),
                new DroneClientVm("d2-2", "VN-22", "M350", "DJI", "available", "hub-d2", "hub-d2", 5.0, 30000.0, 95.0, 25.0, List.of(), null),
                new DroneClientVm("d2-3", "VN-23", "M350", "DJI", "available", "hub-d2", "hub-d2", 5.0, 30000.0, 95.0, 35.0, List.of(), null)
        );
        FleetConfiguration twoSlotCfg = FleetConfiguration.builder()
                .id("cfg-2")
                .name("Two Slot")
                .weights(ScoringWeightsVm.balancedDefault())
                .thresholds(new FleetThresholdsVm(2, 90, 30, 2, 2, 70, null, null, false))
                .isPreset(false)
                .isActive(true)
                .build();

        when(configRepository.findFirstByIsActiveTrue()).thenReturn(Optional.of(twoSlotCfg));
        when(rebalancingRepository.countByStatus(RebalancingStatus.IN_PROGRESS)).thenReturn(0L);
        when(interopClient.getAllDrones(null)).thenReturn(drones);
        when(interopClient.getAllHubs()).thenReturn(List.of(donorEast, donorWest, needyNear, needyFar));
        when(interopClient.getActiveBatteryLevelsByDrone()).thenReturn(java.util.Map.of(
                "d1-1", 95.0, "d1-2", 95.0, "d1-3", 95.0,
                "d2-1", 95.0, "d2-2", 95.0, "d2-3", 95.0));

        List<RebalancingRecommendationVm> recs = fleetService.analyzeRebalancingNeeds();

        assertThat(recs).hasSize(2);
        assertThat(recs).extracting(r -> r.targetHub().hubId()).containsExactlyInAnyOrder("hub-n1", "hub-n2");
        assertThat(recs).anySatisfy(r -> {
            assertThat(r.sourceHub().hubId()).isEqualTo("hub-d1");
            assertThat(r.targetHub().hubId()).isEqualTo("hub-n1");
            assertThat(r.recommendedDrone().id()).isEqualTo("d1-1");
        });
        assertThat(recs).anySatisfy(r -> {
            assertThat(r.sourceHub().hubId()).isEqualTo("hub-d2");
            assertThat(r.targetHub().hubId()).isEqualTo("hub-n2");
            assertThat(r.recommendedDrone().id()).isEqualTo("d2-1");
        });
    }
}
