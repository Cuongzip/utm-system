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
import com.utm.flightops.flight.api.viewmodel.flight.FlightDivertPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.LocationVm;
import com.utm.flightops.flight.application.FlightTacticalControlUseCase;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.HubRouteAnchoringEngine;
import com.utm.flightops.flight.domain.engine.TakeoffActivationGate;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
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
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.TransactionRequiredException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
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

    @Test
    @DisplayName("JpaTransactionManager commits MissionFlightLifecycleListener rollup on FLIGHT_COMPLETED in a clean virtual thread transaction")
    void jpaTransactionManager_flightCompleted_rollsUpMissionInSeparateActiveTransaction() {
        JpaTxTestHarness harness = new JpaTxTestHarness();
        FlightRepository flightRepository = mock(FlightRepository.class);
        MissionRepository missionRepository = mock(MissionRepository.class);
        MissionExecutionRepository executionRepository = mock(MissionExecutionRepository.class);
        MissionExecutionLegRepository legRepository = mock(MissionExecutionLegRepository.class);

        Flight flight = Flight.builder()
                .id("flt-jpa-1")
                .flightNumber("FLT-JPA-1")
                .missionId("msn-jpa-1")
                .executionId("exec-jpa-1")
                .legIndex(0)
                .totalLegs(1)
                .droneId("drone-1")
                .departureHubId("hub-a")
                .arrivalHubId("hub-b")
                .status(FlightStatus.ACTIVE)
                .build();
        Mission mission = Mission.builder()
                .id("msn-jpa-1")
                .code("MSN-JPA-1")
                .name("JPA Rollup Mission")
                .departureHubId("hub-a")
                .arrivalHubId("hub-b")
                .status(MissionStatus.EXECUTING)
                .build();
        MissionExecution execution = MissionExecution.builder()
                .id("exec-jpa-1")
                .missionId("msn-jpa-1")
                .status(ExecutionStatus.IN_PROGRESS)
                .totalLegs(1)
                .completedLegs(0)
                .build();
        MissionExecutionLeg leg = MissionExecutionLeg.builder()
                .id("leg-jpa-1")
                .executionId("exec-jpa-1")
                .legIndex(0)
                .flightId("flt-jpa-1")
                .departureHubId("hub-a")
                .arrivalHubId("hub-b")
                .status(LegStatus.ACTIVE)
                .build();

        when(flightRepository.findById("flt-jpa-1")).thenReturn(Optional.of(flight));
        when(flightRepository.findByIdForUpdate("flt-jpa-1")).thenAnswer(inv -> {
            harness.requireActiveTransaction("flight.findByIdForUpdate");
            return Optional.of(flight);
        });
        when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("flight.saveAndFlush");
            return inv.getArgument(0);
        });
        when(executionRepository.findByIdForUpdate("exec-jpa-1")).thenAnswer(inv -> {
            harness.requireActiveTransaction("execution.findByIdForUpdate");
            return Optional.of(execution);
        });
        when(executionRepository.save(any(MissionExecution.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("execution.save");
            return inv.getArgument(0);
        });
        when(legRepository.findByFlightId("flt-jpa-1")).thenReturn(Optional.of(leg));
        when(legRepository.findByExecutionIdOrderByLegIndexAsc("exec-jpa-1")).thenReturn(List.of(leg));
        when(legRepository.save(any(MissionExecutionLeg.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("leg.save");
            return inv.getArgument(0);
        });
        when(missionRepository.findById("msn-jpa-1")).thenReturn(Optional.of(mission));
        when(missionRepository.save(any(Mission.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("mission.save");
            return inv.getArgument(0);
        });

        FlightCommandPortAdapter unusedPort = mock(FlightCommandPortAdapter.class);
        MissionFlightLifecycleUseCase lifecycleUseCase = new MissionFlightLifecycleUseCase(
                missionRepository, executionRepository, OptionalBeanProvider.of(legRepository),
                unusedPort, OptionalBeanProvider.of(harness.txTemplate));
        MissionExecutionServiceImpl missionExecutionService = new MissionExecutionServiceImpl(
                mock(MissionPlanningUseCase.class), mock(MissionExecutionUseCase.class),
                mock(MissionExecutionQueryUseCase.class), mock(MissionExecutionControlUseCase.class),
                mock(MissionLegRecoveryUseCase.class), lifecycleUseCase);
        MissionFlightLifecycleListener delegateListener = new MissionFlightLifecycleListener(missionExecutionService);

        Thread callerThread = Thread.currentThread();
        AtomicBoolean ranOnVirtualThread = new AtomicBoolean(false);
        AtomicReference<Object> outerResourceSeenInListener = new AtomicReference<>("UNSET");
        AtomicReference<String> propagatedPrincipal = new AtomicReference<>();

        FlightLifecycleListener inspectingListener = event -> {
            ranOnVirtualThread.set(Thread.currentThread().isVirtual() && Thread.currentThread() != callerThread);
            outerResourceSeenInListener.set(TransactionSynchronizationManager.getResource(harness.emf));
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            propagatedPrincipal.set(auth != null ? auth.getName() : null);
            delegateListener.onFlightLifecycleEvent(event);
        };

        FlightEventPublisher publisher = FlightEventPublisher.createForTest(
                mock(OutboxPublisher.class), CommonJacksonConfig.SHARED_MAPPER, List.of(inspectingListener));
        FlightExecutionUseCase flightExecutionUseCase = new FlightExecutionUseCase(
                flightRepository, Mappers.getMapper(FlightMapper.class),
                mock(DroneClientService.class), mock(HubClientService.class),
                new FlightStateMachine(), new TakeoffActivationGate(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(publisher), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(harness.txTemplate), 150.0);

        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("pilot-user", "n/a", "ROLE_pilot"));
        try {
            flightExecutionUseCase.completeFlight("flt-jpa-1", "hub-b");
        } finally {
            if (previous == null || previous.getAuthentication() == null) {
                SecurityContextHolder.clearContext();
            } else {
                SecurityContextHolder.setContext(previous);
            }
        }

        assertThat(ranOnVirtualThread).isTrue();
        assertThat(outerResourceSeenInListener.get()).isNull();
        assertThat(propagatedPrincipal.get()).isEqualTo("pilot-user");
        assertThat(leg.getStatus()).isEqualTo(LegStatus.COMPLETED);
        assertThat(execution.getStatus()).isEqualTo(ExecutionStatus.COMPLETED);
        assertThat(execution.getCompletedLegs()).isEqualTo(1);
        assertThat(mission.getStatus()).isEqualTo(MissionStatus.COMPLETED);
        assertThat(harness.commitCount.get()).isGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("JpaTransactionManager commits next-leg FlightCrudUseCase.updateFlight via FlightCommandPort on FLIGHT_DIVERTED")
    void jpaTransactionManager_flightDiverted_updatesNextLegInSeparateActiveTransaction() {
        JpaTxTestHarness harness = new JpaTxTestHarness();
        FlightRepository flightRepository = mock(FlightRepository.class);
        MissionRepository missionRepository = mock(MissionRepository.class);
        MissionExecutionRepository executionRepository = mock(MissionExecutionRepository.class);
        MissionExecutionLegRepository legRepository = mock(MissionExecutionLegRepository.class);
        DroneClientService droneClient = mock(DroneClientService.class);
        HubClientService hubClient = mock(HubClientService.class);

        when(droneClient.getDroneById("drone-1")).thenReturn(Optional.of(
                new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm(
                        "drone-1", "VN-001", "available", 600.0, 5.0, 250.0, 200.0, 12.0, 100.0, 12.0, 40.0,
                        "hub-a", "hub-a", 95.0, 25000.0)));
        when(droneClient.getDroneById("drone-2")).thenReturn(Optional.of(
                new com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm(
                        "drone-2", "VN-002", "available", 600.0, 5.0, 250.0, 200.0, 12.0, 100.0, 12.0, 40.0,
                        "hub-b", "hub-b", 95.0, 25000.0)));
        when(hubClient.getHubById("hub-c")).thenReturn(Optional.of(
                new com.utm.flightops.flight.api.viewmodel.client.HubBriefVm(
                        "hub-c", "HC", "Hub C", new LocationVm(10.81, 106.74), 10.0)));
        when(hubClient.getHubById("hub-d")).thenReturn(Optional.of(
                new com.utm.flightops.flight.api.viewmodel.client.HubBriefVm(
                        "hub-d", "HD", "Divert Hub D", new LocationVm(10.78, 106.71), 10.0)));

        ZonedDateTime leg1Departure = ZonedDateTime.now().plusHours(2);
        ZonedDateTime leg1Arrival = leg1Departure.plusHours(1);
        Flight leg0Flight = Flight.builder()
                .id("flt-div-1")
                .flightNumber("FLT-DIV-1")
                .missionId("msn-div-1")
                .executionId("exec-div-1")
                .legIndex(0)
                .totalLegs(2)
                .droneId("drone-1")
                .departureHubId("hub-a")
                .arrivalHubId("hub-b")
                .cruisingAltitudeM(60.0)
                .payloadWeightKg(1.0)
                .plannedRoute(GeoJsonLineString.of(List.of(
                        List.of(106.70, 10.77, 60.0),
                        List.of(106.72, 10.79, 60.0))))
                .status(FlightStatus.ACTIVE)
                .operationalIntentState(OperationalIntentState.ACTIVATED)
                .build();
        Flight leg1Flight = Flight.builder()
                .id("flt-div-2")
                .flightNumber("FLT-DIV-2")
                .missionId("msn-div-1")
                .executionId("exec-div-1")
                .legIndex(1)
                .totalLegs(2)
                .droneId("drone-2")
                .departureHubId("hub-b")
                .arrivalHubId("hub-c")
                .scheduledDeparture(leg1Departure)
                .scheduledArrival(leg1Arrival)
                .cruisingAltitudeM(60.0)
                .payloadWeightKg(1.0)
                .status(FlightStatus.AUTHORIZED)
                .authorizationStatus(FlightAuthorizationStatus.APPROVED)
                .operationalIntentState(OperationalIntentState.PLANNED)
                .build();

        Mission mission = Mission.builder()
                .id("msn-div-1")
                .code("MSN-DIV-1")
                .name("Diversion Relay Mission")
                .departureHubId("hub-a")
                .arrivalHubId("hub-c")
                .status(MissionStatus.EXECUTING)
                .build();
        MissionExecution execution = MissionExecution.builder()
                .id("exec-div-1")
                .missionId("msn-div-1")
                .status(ExecutionStatus.IN_PROGRESS)
                .totalLegs(2)
                .completedLegs(0)
                .build();
        MissionExecutionLeg leg0 = MissionExecutionLeg.builder()
                .id("leg-div-0")
                .executionId("exec-div-1")
                .legIndex(0)
                .flightId("flt-div-1")
                .departureHubId("hub-a")
                .arrivalHubId("hub-b")
                .status(LegStatus.ACTIVE)
                .build();
        MissionExecutionLeg leg1 = MissionExecutionLeg.builder()
                .id("leg-div-1")
                .executionId("exec-div-1")
                .legIndex(1)
                .flightId("flt-div-2")
                .departureHubId("hub-b")
                .arrivalHubId("hub-c")
                .status(LegStatus.AUTHORIZED)
                .build();

        Map<String, Flight> flightStore = Map.of("flt-div-1", leg0Flight, "flt-div-2", leg1Flight);
        when(flightRepository.findById(any())).thenAnswer(inv -> Optional.ofNullable(flightStore.get(inv.getArgument(0))));
        when(flightRepository.findByIdForUpdate(any())).thenAnswer(inv -> {
            harness.requireActiveTransaction("flight.findByIdForUpdate");
            return Optional.ofNullable(flightStore.get(inv.getArgument(0)));
        });
        when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("flight.saveAndFlush");
            return inv.getArgument(0);
        });
        when(executionRepository.findByIdForUpdate("exec-div-1")).thenAnswer(inv -> {
            harness.requireActiveTransaction("execution.findByIdForUpdate");
            return Optional.of(execution);
        });
        when(executionRepository.save(any(MissionExecution.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("execution.save");
            return inv.getArgument(0);
        });
        when(legRepository.findByFlightId("flt-div-1")).thenReturn(Optional.of(leg0));
        when(legRepository.findByFlightId("flt-div-2")).thenReturn(Optional.of(leg1));
        when(legRepository.findByExecutionIdOrderByLegIndexAsc("exec-div-1")).thenReturn(List.of(leg0, leg1));
        when(legRepository.save(any(MissionExecutionLeg.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("leg.save");
            return inv.getArgument(0);
        });
        when(missionRepository.findById("msn-div-1")).thenReturn(Optional.of(mission));
        when(missionRepository.save(any(Mission.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("mission.save");
            return inv.getArgument(0);
        });

        AtomicReference<FlightLifecycleListener> listenerRef = new AtomicReference<>();
        FlightEventPublisher publisher = FlightEventPublisher.createForTest(
                mock(OutboxPublisher.class), CommonJacksonConfig.SHARED_MAPPER,
                List.of(event -> {
                    FlightLifecycleListener delegate = listenerRef.get();
                    if (delegate != null) {
                        delegate.onFlightLifecycleEvent(event);
                    }
                }));
        FlightMapper flightMapper = Mappers.getMapper(FlightMapper.class);
        FlightStateMachine stateMachine = new FlightStateMachine();

        FlightCrudUseCase crudUseCase = new FlightCrudUseCase(
                flightRepository, flightMapper, droneClient, hubClient, stateMachine,
                new HubRouteAnchoringEngine(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(publisher), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(harness.txTemplate));
        FlightContingencySupport contingencySupport = new FlightContingencySupport(
                flightRepository, droneClient, hubClient, stateMachine, new FlightContingencyCalculator(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.of(publisher),
                OptionalBeanProvider.empty(), OptionalBeanProvider.of(harness.txTemplate), 15L);
        FlightContingencyUseCase contingencyUseCase = new FlightContingencyUseCase(
                flightRepository, flightMapper, stateMachine, new FlightContingencyCalculator(), contingencySupport);
        FlightServiceImpl flightService = new FlightServiceImpl(
                mock(FlightQueryUseCase.class), crudUseCase, mock(FlightAuthorizationUseCase.class),
                mock(FlightExecutionUseCase.class), contingencyUseCase,
                mock(FlightTacticalControlUseCase.class), OptionalBeanProvider.empty());
        FlightCommandPortAdapter flightCommandPort = new FlightCommandPortAdapter(flightService);

        MissionFlightLifecycleUseCase lifecycleUseCase = new MissionFlightLifecycleUseCase(
                missionRepository, executionRepository, OptionalBeanProvider.of(legRepository),
                flightCommandPort, OptionalBeanProvider.of(harness.txTemplate));
        MissionExecutionServiceImpl missionExecutionService = new MissionExecutionServiceImpl(
                mock(MissionPlanningUseCase.class), mock(MissionExecutionUseCase.class),
                mock(MissionExecutionQueryUseCase.class), mock(MissionExecutionControlUseCase.class),
                mock(MissionLegRecoveryUseCase.class), lifecycleUseCase);
        listenerRef.set(new MissionFlightLifecycleListener(missionExecutionService));

        contingencyUseCase.executeDivert("flt-div-1", new FlightDivertPostVm("hub-d", "Weather diversion"));

        assertThat(leg0Flight.getStatus()).isEqualTo(FlightStatus.DIVERTED);
        assertThat(leg0.getStatus()).isEqualTo(LegStatus.DIVERTED);
        assertThat(leg0.getArrivalHubId()).isEqualTo("hub-d");
        assertThat(leg1.getDepartureHubId()).isEqualTo("hub-d");
        assertThat(leg1.getStatus()).isEqualTo(LegStatus.PLANNED);
        assertThat(execution.getStatus()).isEqualTo(ExecutionStatus.PAUSED);
        assertThat(mission.getStatus()).isEqualTo(MissionStatus.PAUSED);
        assertThat(leg1Flight.getDepartureHubId()).isEqualTo("hub-d");
        assertThat(leg1Flight.getStatus()).isEqualTo(FlightStatus.SCHEDULED);
        assertThat(leg1Flight.getAuthorizationStatus()).isEqualTo(FlightAuthorizationStatus.PENDING);
        assertThat(harness.commitCount.get()).isGreaterThanOrEqualTo(3);
    }

    @Test
    @DisplayName("JpaTransactionManager commits FleetFlightLifecycleListener rebalancing completion on FLIGHT_COMPLETED")
    void jpaTransactionManager_flightCompleted_autoCompletesRebalancingInSeparateActiveTransaction() {
        JpaTxTestHarness harness = new JpaTxTestHarness();
        FlightRepository flightRepository = mock(FlightRepository.class);
        RebalancingTaskRepository rebalancingRepo = mock(RebalancingTaskRepository.class);
        FleetInteropClientService interopClient = mock(FleetInteropClientService.class);

        Flight flight = Flight.builder()
                .id("flt-rebal-jpa-1")
                .flightNumber("FLT-REBAL-JPA")
                .droneId("drone-rebal-1")
                .departureHubId("hub-a")
                .arrivalHubId("hub-b")
                .status(FlightStatus.ACTIVE)
                .build();
        RebalancingTask task = RebalancingTask.builder()
                .id("reb-jpa-1")
                .sourceHubId("hub-a")
                .targetHubId("hub-b")
                .droneId("drone-rebal-1")
                .repositioningFlightId("flt-rebal-jpa-1")
                .status(RebalancingStatus.IN_PROGRESS)
                .build();

        when(flightRepository.findById("flt-rebal-jpa-1")).thenReturn(Optional.of(flight));
        when(flightRepository.findByIdForUpdate("flt-rebal-jpa-1")).thenAnswer(inv -> {
            harness.requireActiveTransaction("flight.findByIdForUpdate");
            return Optional.of(flight);
        });
        when(flightRepository.saveAndFlush(any(Flight.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("flight.saveAndFlush");
            return inv.getArgument(0);
        });
        when(rebalancingRepo.findFirstByRepositioningFlightIdAndStatus(
                "flt-rebal-jpa-1", RebalancingStatus.IN_PROGRESS))
                .thenAnswer(inv -> {
                    harness.requireActiveTransaction("rebalancing.findFirstByRepositioningFlightIdAndStatus");
                    return Optional.of(task);
                });
        when(rebalancingRepo.findById("reb-jpa-1")).thenAnswer(inv -> {
            harness.requireActiveTransaction("rebalancing.findById");
            return Optional.of(task);
        });
        when(rebalancingRepo.save(any(RebalancingTask.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("rebalancing.save");
            return inv.getArgument(0);
        });
        doAnswer(inv -> {
            harness.requireActiveTransaction("rebalancing.flush");
            return null;
        }).when(rebalancingRepo).flush();

        AtomicReference<String> interopPrincipal = new AtomicReference<>();
        AtomicReference<Object> interopTxResource = new AtomicReference<>("UNSET");
        doAnswer(inv -> {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            interopPrincipal.set(auth != null ? auth.getName() : null);
            interopTxResource.set(TransactionSynchronizationManager.getResource(harness.emf));
            return null;
        }).when(interopClient).updateDroneHub("drone-rebal-1", "hub-b");

        FleetRebalancingUseCase rebalancingUseCase = new FleetRebalancingUseCase(
                rebalancingRepo, interopClient, mock(FleetConfigUseCase.class),
                Mappers.getMapper(FleetMapper.class), OptionalBeanProvider.of(harness.txTemplate));
        FleetServiceImpl fleetService = new FleetServiceImpl(
                mock(FleetOverviewUseCase.class), mock(FleetAssignmentUseCase.class),
                mock(FleetRebalancingAnalysisUseCase.class), rebalancingUseCase, mock(FleetConfigUseCase.class));
        FleetFlightLifecycleListener listener = new FleetFlightLifecycleListener(fleetService);

        FlightEventPublisher publisher = FlightEventPublisher.createForTest(
                mock(OutboxPublisher.class), CommonJacksonConfig.SHARED_MAPPER, List.of(listener));
        FlightExecutionUseCase flightExecutionUseCase = new FlightExecutionUseCase(
                flightRepository, Mappers.getMapper(FlightMapper.class),
                mock(DroneClientService.class), mock(HubClientService.class),
                new FlightStateMachine(), new TakeoffActivationGate(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.empty(), OptionalBeanProvider.empty(), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(publisher), OptionalBeanProvider.empty(),
                OptionalBeanProvider.of(harness.txTemplate), 150.0);

        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("ops-user", "n/a", "ROLE_atc"));
        try {
            flightExecutionUseCase.completeFlight("flt-rebal-jpa-1", "hub-b");
        } finally {
            if (previous == null || previous.getAuthentication() == null) {
                SecurityContextHolder.clearContext();
            } else {
                SecurityContextHolder.setContext(previous);
            }
        }

        assertThat(task.getStatus()).isEqualTo(RebalancingStatus.COMPLETED);
        assertThat(task.getCompletedAt()).isNotNull();
        assertThat(interopPrincipal.get()).isEqualTo("ops-user");
        assertThat(interopTxResource.get()).isNull();
        assertThat(harness.commitCount.get()).isGreaterThanOrEqualTo(2);
        verify(rebalancingRepo).save(task);
        verify(interopClient).updateDroneHub("drone-rebal-1", "hub-b");
        verify(interopClient).updateDroneStatus("drone-rebal-1", "available");
    }

    private static final class JpaTxTestHarness {
        final EntityManagerFactory emf = mock(EntityManagerFactory.class);
        final JpaTransactionManager transactionManager;
        final TransactionTemplate txTemplate;
        final AtomicInteger commitCount = new AtomicInteger();

        JpaTxTestHarness() {
            when(emf.createEntityManager()).thenAnswer(inv -> createTrackingEntityManager());
            this.transactionManager = new JpaTransactionManager(emf);
            this.transactionManager.afterPropertiesSet();
            this.txTemplate = new TransactionTemplate(transactionManager);
        }

        void requireActiveTransaction(String operation) {
            Object resource = TransactionSynchronizationManager.getResource(emf);
            if (!(resource instanceof EntityManagerHolder holder)) {
                throw new TransactionRequiredException("No EntityManagerHolder bound for " + operation);
            }
            EntityManager em = holder.getEntityManager();
            if (em == null || !em.isOpen() || !em.getTransaction().isActive()) {
                throw new TransactionRequiredException("No active transaction is in progress for " + operation);
            }
        }

        private EntityManager createTrackingEntityManager() {
            EntityManager em = mock(EntityManager.class);
            EntityTransaction tx = mock(EntityTransaction.class);
            AtomicBoolean open = new AtomicBoolean(true);
            AtomicBoolean active = new AtomicBoolean(false);
            AtomicBoolean rollbackOnly = new AtomicBoolean(false);

            doAnswer(inv -> {
                active.set(true);
                return null;
            }).when(tx).begin();
            doAnswer(inv -> {
                if (!active.get()) {
                    throw new IllegalStateException("Cannot commit inactive EntityTransaction");
                }
                active.set(false);
                commitCount.incrementAndGet();
                return null;
            }).when(tx).commit();
            doAnswer(inv -> {
                active.set(false);
                return null;
            }).when(tx).rollback();
            when(tx.isActive()).thenAnswer(inv -> active.get());
            when(tx.getRollbackOnly()).thenAnswer(inv -> rollbackOnly.get());
            doAnswer(inv -> {
                rollbackOnly.set(true);
                return null;
            }).when(tx).setRollbackOnly();

            when(em.getTransaction()).thenReturn(tx);
            when(em.isOpen()).thenAnswer(inv -> open.get());
            doAnswer(inv -> {
                open.set(false);
                return null;
            }).when(em).close();
            doAnswer(inv -> {
                if (!open.get() || !active.get()) {
                    throw new TransactionRequiredException("No transaction is in progress for flush");
                }
                return null;
            }).when(em).flush();
            return em;
        }
    }
}
