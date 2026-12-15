package com.utm.flightops;

import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.fleet.application.DroneScoringPortAdapter;
import com.utm.flightops.fleet.application.FleetAssignmentUseCase;
import com.utm.flightops.fleet.application.FleetConfigUseCase;
import com.utm.flightops.fleet.application.FleetFlightLifecycleListener;
import com.utm.flightops.fleet.application.FleetOverviewUseCase;
import com.utm.flightops.fleet.application.FleetRebalancingAnalysisUseCase;
import com.utm.flightops.fleet.application.FleetRebalancingUseCase;
import com.utm.flightops.fleet.application.FleetServiceImpl;
import com.utm.flightops.fleet.domain.model.RebalancingStatus;
import com.utm.flightops.fleet.infrastructure.client.FleetInteropClientService;
import com.utm.flightops.fleet.infrastructure.mapper.FleetMapper;
import com.utm.flightops.fleet.infrastructure.persistence.entity.RebalancingTask;
import com.utm.flightops.fleet.infrastructure.persistence.repository.RebalancingTaskRepository;
import com.utm.flightops.fleet.api.FleetMissionSummary;
import com.utm.flightops.flight.api.FlightBriefSummary;
import com.utm.flightops.flight.api.FlightLifecycleListener;
import com.utm.flightops.flight.api.MissionLookupSummary;
import com.utm.flightops.mission.api.viewmodel.mission.MissionListVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPostVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;
import com.utm.flightops.mission.application.MissionFleetSpiAdapter;
import com.utm.flightops.mission.application.MissionService;
import com.utm.flightops.flight.application.FlightAuthorizationUseCase;
import com.utm.flightops.flight.application.FlightCommandPortAdapter;
import com.utm.flightops.flight.application.FlightContingencySupport;
import com.utm.flightops.flight.application.FlightContingencyUseCase;
import com.utm.flightops.flight.application.FlightCrudUseCase;
import com.utm.flightops.flight.application.FlightExecutionUseCase;
import com.utm.flightops.flight.application.FlightQueryUseCase;
import com.utm.flightops.flight.application.FlightServiceImpl;
import com.utm.flightops.flight.application.FlightTacticalControlUseCase;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.HubRouteAnchoringEngine;
import com.utm.flightops.flight.domain.engine.TakeoffActivationGate;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.config.OptionalBeanProvider;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.execution.LegDroneAssignmentVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutePostVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionResultVm;
import com.utm.flightops.mission.application.FleetScoringServiceImpl;
import com.utm.flightops.mission.application.MissionDroneAssignmentCoordinator;
import com.utm.flightops.mission.application.MissionExecutionControlUseCase;
import com.utm.flightops.mission.application.MissionExecutionQueryUseCase;
import com.utm.flightops.mission.application.MissionExecutionServiceImpl;
import com.utm.flightops.mission.application.MissionExecutionUseCase;
import com.utm.flightops.mission.application.MissionFleetScoringUseCase;
import com.utm.flightops.mission.application.MissionFlightLifecycleListener;
import com.utm.flightops.mission.application.MissionFlightLifecycleUseCase;
import com.utm.flightops.mission.application.MissionLegRecoveryUseCase;
import com.utm.flightops.mission.application.MissionLookupSpiAdapter;
import com.utm.flightops.mission.application.MissionPlanningUseCase;
import com.utm.flightops.mission.domain.engine.HubGraphBridge;
import com.utm.flightops.mission.domain.engine.HubStopoverPlanner;
import com.utm.flightops.mission.domain.engine.MissionEnergyCalculator;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.engine.RelayAssignmentOptimizer;
import com.utm.flightops.mission.domain.model.ExecutionMode;
import com.utm.flightops.mission.domain.model.ExecutionStatus;
import com.utm.flightops.mission.domain.model.LegStatus;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.infrastructure.mapper.MissionExecutionMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecution;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecutionLeg;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionLegRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import com.utm.starter.outbox.OutboxEvent;
import com.utm.starter.outbox.OutboxPublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("In-Process Orchestration Tests: Mission <-> Flight <-> Fleet Zero-HTTP Integration")
class FlightOpsInProcessOrchestrationTest {

    @Test
    @DisplayName("Multi-leg mission creates linked flights via FlightCommandPort and rolls up completion via FlightLifecycleListener with outbox publishing")
    void multiLegMission_inProcessExecutionAndLifecycleRollup_completesWithoutHttp() {
        Map<String, Flight> flightStore = new LinkedHashMap<>();
        AtomicInteger flightSeq = new AtomicInteger(1);

        FlightRepository flightRepository = mock(FlightRepository.class);
        when(flightRepository.existsByFlightNumber(any())).thenReturn(false);
        when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> {
            Flight f = inv.getArgument(0);
            if (f.getId() == null) {
                f.setId("flt-inproc-" + flightSeq.getAndIncrement());
            }
            flightStore.put(f.getId(), f);
            return f;
        });
        when(flightRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(flightStore.get(inv.getArgument(0))));

        DroneClientService flightDroneClient = mock(DroneClientService.class);
        HubClientService flightHubClient = mock(HubClientService.class);
        when(flightDroneClient.getDroneById("drone-1")).thenReturn(Optional.of(
                new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm(
                        "drone-1", "VN-001", "available", 600.0, 5.0, 250.0, 200.0, 12.0, 100.0, 12.0, 40.0,
                        "hub-a", "hub-a", 95.0, 25000.0)));
        when(flightDroneClient.getDroneById("drone-2")).thenReturn(Optional.of(
                new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm(
                        "drone-2", "VN-002", "available", 600.0, 5.0, 250.0, 200.0, 12.0, 100.0, 12.0, 40.0,
                        "hub-b", "hub-b", 95.0, 25000.0)));
        when(flightHubClient.getHubById("hub-a")).thenReturn(Optional.of(
                new com.utm.flightops.flight.api.viewmodel.client.HubBriefVm("hub-a", "HA", "Hub A",
                        new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.77, 106.70), 10.0)));
        when(flightHubClient.getHubById("hub-b")).thenReturn(Optional.of(
                new com.utm.flightops.flight.api.viewmodel.client.HubBriefVm("hub-b", "HB", "Hub B",
                        new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.79, 106.72), 10.0)));
        when(flightHubClient.getHubById("hub-c")).thenReturn(Optional.of(
                new com.utm.flightops.flight.api.viewmodel.client.HubBriefVm("hub-c", "HC", "Hub C",
                        new com.utm.flightops.flight.api.viewmodel.flight.LocationVm(10.81, 106.74), 10.0)));

        MissionRepository missionRepository = mock(MissionRepository.class);
        WaypointRepository waypointRepository = mock(WaypointRepository.class);
        MissionExecutionRepository executionRepository = mock(MissionExecutionRepository.class);
        MissionExecutionLegRepository legRepository = mock(MissionExecutionLegRepository.class);
        com.utm.flightops.mission.infrastructure.client.DroneClientService missionDroneClient =
                mock(com.utm.flightops.mission.infrastructure.client.DroneClientService.class);
        com.utm.flightops.mission.infrastructure.client.HubClientService missionHubClient =
                mock(com.utm.flightops.mission.infrastructure.client.HubClientService.class);

        Mission mission = Mission.builder()
                .id("msn-inproc-1")
                .code("MSN-INPROC-1")
                .name("In-Process Multi-Leg Relay")
                .departureHubId("hub-a")
                .arrivalHubId("hub-c")
                .payloadWeightKg(2.0)
                .status(MissionStatus.SCHEDULED)
                .build();
        List<Waypoint> waypoints = List.of(
                Waypoint.builder().id("wp-1").sequence(1).latitude(10.77).longitude(106.70).altitude(60.0)
                        .stopoverType(StopoverType.NONE).build(),
                Waypoint.builder().id("wp-2").sequence(2).latitude(10.79).longitude(106.72).altitude(60.0)
                        .hubId("hub-b").stopoverType(StopoverType.RECHARGE).groundTimeMinutes(15).build(),
                Waypoint.builder().id("wp-3").sequence(3).latitude(10.81).longitude(106.74).altitude(60.0)
                        .stopoverType(StopoverType.NONE).build());

        Map<String, MissionExecution> execStore = new LinkedHashMap<>();
        List<MissionExecutionLeg> legStore = new ArrayList<>();

        when(missionRepository.findById("msn-inproc-1")).thenReturn(Optional.of(mission));
        when(missionRepository.saveAndFlush(any(Mission.class))).thenAnswer(inv -> inv.getArgument(0));
        when(missionRepository.save(any(Mission.class))).thenAnswer(inv -> inv.getArgument(0));
        when(waypointRepository.findByMissionIdOrderBySequenceAsc("msn-inproc-1")).thenReturn(waypoints);
        when(executionRepository.saveAndFlush(any(MissionExecution.class))).thenAnswer(inv -> {
            MissionExecution e = inv.getArgument(0);
            if (e.getId() == null) {
                e.setId("exec-inproc-1");
            }
            execStore.put(e.getId(), e);
            return e;
        });
        when(executionRepository.save(any(MissionExecution.class))).thenAnswer(inv -> {
            MissionExecution e = inv.getArgument(0);
            execStore.put(e.getId(), e);
            return e;
        });
        when(executionRepository.findByIdForUpdate(any())).thenAnswer(inv -> Optional.ofNullable(execStore.get(inv.getArgument(0))));
        when(executionRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(execStore.get(inv.getArgument(0))));
        when(legRepository.saveAllAndFlush(anyList())).thenAnswer(inv -> {
            List<MissionExecutionLeg> list = inv.getArgument(0);
            legStore.clear();
            legStore.addAll(list);
            return list;
        });
        when(legRepository.save(any(MissionExecutionLeg.class))).thenAnswer(inv -> inv.getArgument(0));
        when(legRepository.findByFlightId(any())).thenAnswer(inv -> {
            String fId = inv.getArgument(0);
            return legStore.stream().filter(l -> fId.equals(l.getFlightId())).findFirst();
        });
        when(legRepository.findByExecutionIdOrderByLegIndexAsc(any())).thenAnswer(inv -> List.copyOf(legStore));

        when(missionDroneClient.getDroneById("drone-1")).thenReturn(Optional.of(
                new DroneBriefVm("drone-1", "VN-001", "available", "hub-a")));
        when(missionDroneClient.getDroneById("drone-2")).thenReturn(Optional.of(
                new DroneBriefVm("drone-2", "VN-002", "available", "hub-b")));
        when(missionHubClient.getHubsByIds(any())).thenReturn(Map.of(
                "hub-a", new HubBriefVm("hub-a", "HA", "Hub A", 10.77, 106.70, null),
                "hub-b", new HubBriefVm("hub-b", "HB", "Hub B", 10.79, 106.72, null),
                "hub-c", new HubBriefVm("hub-c", "HC", "Hub C", 10.81, 106.74, null)));

        OutboxPublisher outboxPublisher = mock(OutboxPublisher.class);
        List<FlightLifecycleListener> listeners = new ArrayList<>();
        FlightEventPublisher eventPublisher = FlightEventPublisher.createForTest(
                outboxPublisher, CommonJacksonConfig.SHARED_MAPPER, listeners);

        FlightMapper flightMapper = Mappers.getMapper(FlightMapper.class);
        FlightStateMachine stateMachine = new FlightStateMachine();
        FlightQueryUseCase flightQueryUseCase = new FlightQueryUseCase(flightRepository, flightMapper);
        FlightCrudUseCase flightCrudUseCase = new FlightCrudUseCase(
                flightRepository, flightMapper, flightDroneClient, flightHubClient,
                stateMachine, new HubRouteAnchoringEngine(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.of(eventPublisher),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty());
        FlightAuthorizationUseCase flightAuthUseCase = new FlightAuthorizationUseCase(
                flightRepository, flightMapper, flightDroneClient, flightHubClient, stateMachine,
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.of(eventPublisher), OptionalBeanProvider.empty());
        FlightExecutionUseCase flightExecUseCase = new FlightExecutionUseCase(
                flightRepository, flightMapper, flightDroneClient, flightHubClient,
                stateMachine, new TakeoffActivationGate(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(new MissionLookupSpiAdapter(missionRepository, waypointRepository, executionRepository)),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(eventPublisher), OptionalBeanProvider.empty(),
                OptionalBeanProvider.empty(), 150.0);
        FlightContingencySupport contingencySupport = new FlightContingencySupport(
                flightRepository, flightDroneClient, flightHubClient, stateMachine, new FlightContingencyCalculator(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.of(eventPublisher),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), 15L);
        FlightContingencyUseCase contingencyUseCase = new FlightContingencyUseCase(
                flightRepository, flightMapper, stateMachine, new FlightContingencyCalculator(), contingencySupport);
        FlightTacticalControlUseCase tacticalUseCase = new FlightTacticalControlUseCase(
                flightRepository, flightMapper, flightHubClient, stateMachine, new HubRouteAnchoringEngine(),
                new FlightContingencyCalculator(), OptionalBeanProvider.empty(), OptionalBeanProvider.of(eventPublisher),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), 15L);
        FlightServiceImpl flightService = new FlightServiceImpl(
                flightQueryUseCase, flightCrudUseCase, flightAuthUseCase, flightExecUseCase,
                contingencyUseCase, tacticalUseCase, OptionalBeanProvider.empty());
        FlightCommandPortAdapter flightCommandPort = new FlightCommandPortAdapter(flightService);

        MissionEnergyCalculator energyCalc = new MissionEnergyCalculator();
        MultiLegRouteSplitter splitter = new MultiLegRouteSplitter(energyCalc);
        HubGraphBridge bridge = new HubGraphBridge(energyCalc);
        HubStopoverPlanner planner = new HubStopoverPlanner(energyCalc, bridge);
        MissionFleetScoringUseCase scoringUseCase = new MissionFleetScoringUseCase(
                missionRepository, waypointRepository, missionDroneClient, OptionalBeanProvider.of(missionHubClient),
                splitter, DroneScoringPortAdapter.createDefault());
        FleetScoringServiceImpl missionScoring = new FleetScoringServiceImpl(scoringUseCase);
        MissionExecutionMapper executionMapper = Mappers.getMapper(MissionExecutionMapper.class);

        MissionExecutionServiceImpl missionExecutionService = new MissionExecutionServiceImpl(
                new MissionPlanningUseCase(missionRepository, waypointRepository, missionDroneClient, missionScoring,
                        OptionalBeanProvider.of(missionHubClient), OptionalBeanProvider.empty(), splitter, planner, bridge),
                new MissionExecutionUseCase(missionRepository, waypointRepository, executionRepository, executionMapper,
                        missionDroneClient, flightCommandPort, OptionalBeanProvider.of(legRepository),
                        OptionalBeanProvider.of(missionHubClient),
                        new MissionDroneAssignmentCoordinator(missionDroneClient, missionScoring, splitter,
                                new RelayAssignmentOptimizer(energyCalc)),
                        splitter, energyCalc, planner, OptionalBeanProvider.empty()),
                new MissionExecutionQueryUseCase(executionRepository, OptionalBeanProvider.of(legRepository), executionMapper),
                new MissionExecutionControlUseCase(missionRepository, executionRepository, executionMapper,
                        missionDroneClient, flightCommandPort, OptionalBeanProvider.of(legRepository), OptionalBeanProvider.empty()),
                new MissionLegRecoveryUseCase(missionRepository, waypointRepository, executionRepository, executionMapper,
                        missionDroneClient, flightCommandPort, OptionalBeanProvider.of(legRepository),
                        OptionalBeanProvider.of(missionHubClient), splitter, OptionalBeanProvider.empty()),
                new MissionFlightLifecycleUseCase(missionRepository, executionRepository,
                        OptionalBeanProvider.of(legRepository), flightCommandPort, OptionalBeanProvider.empty()));

        listeners.add(new MissionFlightLifecycleListener(missionExecutionService));
        FlightEventPublisher wiredPublisher = FlightEventPublisher.createForTest(
                outboxPublisher, CommonJacksonConfig.SHARED_MAPPER, listeners);
        FlightExecutionUseCase wiredFlightExec = new FlightExecutionUseCase(
                flightRepository, flightMapper, flightDroneClient, flightHubClient,
                stateMachine, new TakeoffActivationGate(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(new MissionLookupSpiAdapter(missionRepository, waypointRepository, executionRepository)),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(wiredPublisher), OptionalBeanProvider.empty(),
                OptionalBeanProvider.empty(), 150.0);

        MissionExecutePostVm postVm = new MissionExecutePostVm(
                null, "pilot-1", false, ExecutionMode.MULTI_DRONE_RELAY,
                List.of(new LegDroneAssignmentVm(0, "drone-1"), new LegDroneAssignmentVm(1, "drone-2")), false);

        MissionExecutionResultVm result = missionExecutionService.executeMission("msn-inproc-1", postVm);

        assertThat(result.flights()).hasSize(2);
        Flight leg0Flight = flightStore.get("flt-inproc-1");
        Flight leg1Flight = flightStore.get("flt-inproc-2");
        assertThat(leg0Flight).isNotNull();
        assertThat(leg1Flight).isNotNull();
        assertThat(leg1Flight.getDependsOnFlightId()).isEqualTo("flt-inproc-1");

        leg0Flight.setStatus(FlightStatus.ACTIVE);
        wiredFlightExec.completeFlight("flt-inproc-1", "hub-b");
        assertThat(legStore.get(0).getStatus()).isEqualTo(LegStatus.COMPLETED);
        assertThat(execStore.get("exec-inproc-1").getCompletedLegs()).isEqualTo(1);
        assertThat(execStore.get("exec-inproc-1").getStatus()).isEqualTo(ExecutionStatus.IN_PROGRESS);

        leg1Flight.setStatus(FlightStatus.ACTIVE);
        wiredFlightExec.completeFlight("flt-inproc-2", "hub-c");
        assertThat(legStore.get(1).getStatus()).isEqualTo(LegStatus.COMPLETED);
        assertThat(execStore.get("exec-inproc-1").getCompletedLegs()).isEqualTo(2);
        assertThat(execStore.get("exec-inproc-1").getStatus()).isEqualTo(ExecutionStatus.COMPLETED);
        assertThat(mission.getStatus()).isEqualTo(MissionStatus.COMPLETED);

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxPublisher, atLeast(4)).publish(outboxCaptor.capture());
        assertThat(outboxCaptor.getAllValues())
                .allMatch(evt -> "utm.flight.events".equals(evt.topic()));
    }

    @Test
    @DisplayName("FleetFlightLifecycleListener auto-completes IN_PROGRESS rebalancing task in-process on FLIGHT_COMPLETED")
    void fleetLifecycleListener_repositioningFlightCompleted_autoCompletesRebalancingTask() {
        RebalancingTaskRepository rebalancingRepo = mock(RebalancingTaskRepository.class);
        FleetInteropClientService interopClient = mock(FleetInteropClientService.class);
        FleetMapper fleetMapper = Mappers.getMapper(FleetMapper.class);

        RebalancingTask task = RebalancingTask.builder()
                .id("reb-inproc-1")
                .sourceHubId("hub-a")
                .targetHubId("hub-b")
                .droneId("drone-rebal-1")
                .repositioningFlightId("flt-rebal-1")
                .status(RebalancingStatus.IN_PROGRESS)
                .build();

        when(rebalancingRepo.findFirstByRepositioningFlightIdAndStatus("flt-rebal-1", RebalancingStatus.IN_PROGRESS))
                .thenReturn(Optional.of(task));
        when(rebalancingRepo.findById("reb-inproc-1")).thenReturn(Optional.of(task));
        when(rebalancingRepo.save(any(RebalancingTask.class))).thenAnswer(inv -> inv.getArgument(0));

        FleetRebalancingUseCase rebalancingUseCase = new FleetRebalancingUseCase(
                rebalancingRepo, interopClient, mock(FleetConfigUseCase.class), fleetMapper, OptionalBeanProvider.empty());
        FleetServiceImpl fleetService = new FleetServiceImpl(
                mock(FleetOverviewUseCase.class), mock(FleetAssignmentUseCase.class),
                mock(FleetRebalancingAnalysisUseCase.class), rebalancingUseCase, mock(FleetConfigUseCase.class));
        FleetFlightLifecycleListener listener = new FleetFlightLifecycleListener(fleetService);

        OutboxPublisher outboxPublisher = mock(OutboxPublisher.class);
        FlightEventPublisher publisher = FlightEventPublisher.createForTest(
                outboxPublisher, CommonJacksonConfig.SHARED_MAPPER, List.of(listener));

        Flight completedRepoFlight = Flight.builder()
                .id("flt-rebal-1")
                .flightNumber("FLT-REBAL-1")
                .droneId("drone-rebal-1")
                .departureHubId("hub-a")
                .arrivalHubId("hub-b")
                .status(FlightStatus.COMPLETED)
                .build();

        publisher.publish(FlightLifecycleEvent.FLIGHT_COMPLETED, completedRepoFlight, "hub-b", null, null);

        assertThat(task.getStatus()).isEqualTo(RebalancingStatus.COMPLETED);
        verify(interopClient).updateDroneHub("drone-rebal-1", "hub-b");
        verify(interopClient).updateDroneStatus("drone-rebal-1", "available");
        verify(outboxPublisher).publish(any(OutboxEvent.class));
    }

    @Test
    @DisplayName("MissionLookupSpiAdapter resolves mission metadata, waypoints, and execution status in-process")
    void missionLookupSpiAdapter_resolvesMissionAndExecutionStatusInProcess() {
        MissionRepository missionRepo = mock(MissionRepository.class);
        WaypointRepository waypointRepo = mock(WaypointRepository.class);
        MissionExecutionRepository executionRepo = mock(MissionExecutionRepository.class);

        Mission mission = Mission.builder()
                .id("msn-look-1")
                .code("MSN-LOOK-1")
                .name("Lookup Test")
                .payloadWeightKg(1.5)
                .departureHubId("hub-a")
                .arrivalHubId("hub-b")
                .estimatedDistance(3200.0)
                .estimatedDuration(300)
                .build();
        Waypoint wp = Waypoint.builder()
                .id("wp-look-1")
                .sequence(1)
                .latitude(10.77)
                .longitude(106.70)
                .altitude(60.0)
                .hoverDurationSec(15)
                .build();
        MissionExecution execution = MissionExecution.builder()
                .id("exec-look-1")
                .missionId("msn-look-1")
                .status(ExecutionStatus.IN_PROGRESS)
                .build();

        when(missionRepo.findById("msn-look-1")).thenReturn(Optional.of(mission));
        when(waypointRepo.findByMissionIdOrderBySequenceAsc("msn-look-1")).thenReturn(List.of(wp));
        when(executionRepo.findById("exec-look-1")).thenReturn(Optional.of(execution));

        MissionLookupSpiAdapter adapter = new MissionLookupSpiAdapter(missionRepo, waypointRepo, executionRepo);
        Optional<MissionLookupSummary> summary = adapter.getMissionById("msn-look-1");

        assertThat(summary).isPresent();
        assertThat(summary.get().code()).isEqualTo("MSN-LOOK-1");
        assertThat(summary.get().waypoints()).hasSize(1);
        assertThat(summary.get().waypoints().getFirst().hoverDurationSec()).isEqualTo(15);
        assertThat(adapter.getExecutionStatus("exec-look-1")).contains("in_progress");
    }

    @Test
    @DisplayName("MissionFleetSpiAdapter bridges fleet mission queries and repositioning mission creation in-process")
    void missionFleetSpiAdapter_queriesAndCreatesRepositioningMissionInProcess() {
        MissionService missionService = mock(MissionService.class);
        MissionVm vm = mock(MissionVm.class);
        when(vm.id()).thenReturn("msn-fl-1");
        when(vm.code()).thenReturn("MSN-FL-1");
        when(vm.name()).thenReturn("Cargo Run");
        when(vm.status()).thenReturn(MissionStatus.SCHEDULED);
        when(vm.departureHubId()).thenReturn("hub-a");
        when(vm.arrivalHubId()).thenReturn("hub-b");
        when(vm.droneId()).thenReturn("drone-1");
        when(vm.payloadWeightKg()).thenReturn(2.0);
        when(vm.estimatedDistance()).thenReturn(4000.0);
        when(vm.estimatedDuration()).thenReturn(360);
        when(vm.requiredCapabilities()).thenReturn(List.of("rtk_gps"));
        when(missionService.getMissions("scheduled", null, null, null, null, 200, 0))
                .thenReturn(new MissionListVm(List.of(vm), 1));
        when(missionService.createMission(any(MissionPostVm.class))).thenReturn(vm);

        MissionFleetSpiAdapter adapter = new MissionFleetSpiAdapter(missionService);
        List<FleetMissionSummary> summaries = adapter.getMissionsByStatus("scheduled");
        Optional<String> repoMissionId = adapter.createRepositioningMission("drone-1", "hub-a", "Hub A", "hub-b", "Hub B");

        assertThat(summaries).hasSize(1);
        assertThat(summaries.getFirst().id()).isEqualTo("msn-fl-1");
        assertThat(repoMissionId).contains("msn-fl-1");
    }

    @Test
    @DisplayName("FlightCommandPortAdapter delegates find, abort, and reassign operations in-process")
    void flightCommandPortAdapter_delegatesQueryAbortAndReassignInProcess() {
        com.utm.flightops.flight.application.FlightService flightService =
                mock(com.utm.flightops.flight.application.FlightService.class);
        com.utm.flightops.flight.api.viewmodel.flight.FlightVm vm =
                mock(com.utm.flightops.flight.api.viewmodel.flight.FlightVm.class);
        when(vm.id()).thenReturn("flt-port-1");
        when(vm.flightNumber()).thenReturn("FLT-PORT-1");
        when(vm.droneId()).thenReturn("drone-1");
        when(vm.status()).thenReturn(FlightStatus.SCHEDULED);
        when(flightService.getFlightById("flt-port-1")).thenReturn(vm);

        FlightCommandPortAdapter adapter = new FlightCommandPortAdapter(flightService);
        Optional<FlightBriefSummary> found = adapter.findFlightById("flt-port-1");

        assertThat(found).isPresent();
        assertThat(found.get().flightNumber()).isEqualTo("FLT-PORT-1");
        assertThat(adapter.abortFlight("flt-port-1", "test abort")).isTrue();
        assertThat(adapter.reassignFlightDrone("flt-port-1", "drone-2")).isTrue();
    }
}
