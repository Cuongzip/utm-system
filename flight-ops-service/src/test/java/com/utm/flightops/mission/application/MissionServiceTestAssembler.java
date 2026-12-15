package com.utm.flightops.mission.application;

import com.utm.flightops.fleet.application.DroneScoringPortAdapter;
import com.utm.flightops.flight.api.FlightCommandPort;
import com.utm.flightops.mission.domain.engine.HubGraphBridge;
import com.utm.flightops.mission.domain.engine.HubStopoverPlanner;
import com.utm.flightops.mission.domain.engine.MissionEnergyCalculator;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.engine.RelayAssignmentOptimizer;
import com.utm.flightops.mission.domain.engine.TemplateVariableInterpolator;
import com.utm.flightops.mission.infrastructure.client.AirspaceClientService;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.mapper.MissionExecutionMapper;
import com.utm.flightops.mission.infrastructure.mapper.MissionMapper;
import com.utm.flightops.mission.infrastructure.mapper.MissionTemplateMapper;
import com.utm.flightops.mission.infrastructure.mapper.WaypointMapper;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionLegRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionTemplateRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Iterator;
import java.util.List;

final class MissionServiceTestAssembler {

    private MissionServiceTestAssembler() {
    }

    static MissionServiceImpl missionService(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            MissionMapper missionMapper,
            WaypointMapper waypointMapper,
            HubClientService hubClientService) {
        MultiLegRouteSplitter splitter = new MultiLegRouteSplitter(new MissionEnergyCalculator());
        ObjectProvider<TransactionTemplate> noTx = providerOf(null);
        MissionCrudUseCase crud = new MissionCrudUseCase(
                missionRepository, waypointRepository, missionMapper, waypointMapper,
                hubClientService, splitter, noTx);
        MissionLifecycleUseCase lifecycle = new MissionLifecycleUseCase(
                missionRepository, missionMapper, waypointMapper, hubClientService, splitter, noTx);
        return new MissionServiceImpl(crud, lifecycle);
    }

    static WaypointServiceImpl waypointService(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            WaypointMapper waypointMapper,
            AirspaceClientService airspaceClientService,
            HubClientService hubClientService,
            DroneClientService droneClientService) {
        MissionEnergyCalculator energyCalc = new MissionEnergyCalculator();
        MultiLegRouteSplitter splitter = new MultiLegRouteSplitter(energyCalc);
        HubStopoverPlanner planner = new HubStopoverPlanner(energyCalc, new HubGraphBridge(energyCalc));
        ObjectProvider<HubClientService> hubProvider = providerOf(hubClientService);
        ObjectProvider<DroneClientService> droneProvider = providerOf(droneClientService);
        ObjectProvider<TransactionTemplate> noTx = providerOf(null);
        WaypointCrudUseCase crud = new WaypointCrudUseCase(
                missionRepository, waypointRepository, waypointMapper, airspaceClientService,
                hubProvider, splitter, noTx);
        WaypointUpdateReorderUseCase updateReorder = new WaypointUpdateReorderUseCase(
                missionRepository, waypointRepository, waypointMapper, airspaceClientService,
                hubProvider, splitter, noTx);
        WaypointAutoPlanUseCase autoPlan = new WaypointAutoPlanUseCase(
                missionRepository, waypointRepository, crud, hubProvider, droneProvider,
                planner, splitter, noTx);
        return new WaypointServiceImpl(crud, updateReorder, autoPlan);
    }

    static MissionTemplateServiceImpl templateService(
            MissionTemplateRepository templateRepository,
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            MissionTemplateMapper templateMapper,
            MissionService missionService,
            HubClientService hubClientService) {
        MultiLegRouteSplitter splitter = new MultiLegRouteSplitter(new MissionEnergyCalculator());
        MissionTemplateUseCase crud = new MissionTemplateUseCase(templateRepository, templateMapper);
        MissionTemplateInstantiationUseCase instantiate = new MissionTemplateInstantiationUseCase(
                crud, templateRepository, missionRepository, waypointRepository, missionService,
                hubClientService, splitter, new TemplateVariableInterpolator(), providerOf(null));
        return new MissionTemplateServiceImpl(crud, instantiate);
    }

    static FleetScoringServiceImpl fleetScoringService(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            DroneClientService droneClientService,
            HubClientService hubClientService) {
        MissionEnergyCalculator energyCalc = new MissionEnergyCalculator();
        MissionFleetScoringUseCase useCase = new MissionFleetScoringUseCase(
                missionRepository, waypointRepository, droneClientService, providerOf(hubClientService),
                new MultiLegRouteSplitter(energyCalc), DroneScoringPortAdapter.createDefault());
        return new FleetScoringServiceImpl(useCase);
    }

    static MissionExecutionServiceImpl executionService(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            MissionExecutionRepository executionRepository,
            MissionExecutionMapper executionMapper,
            DroneClientService droneClientService,
            FlightCommandPort flightCommandPort,
            FleetScoringService fleetScoringService,
            MissionExecutionLegRepository legRepository,
            HubClientService hubClientService,
            AirspaceClientService airspaceClientService) {
        MissionEnergyCalculator energyCalc = new MissionEnergyCalculator();
        MultiLegRouteSplitter splitter = new MultiLegRouteSplitter(energyCalc);
        HubGraphBridge bridge = new HubGraphBridge(energyCalc);
        HubStopoverPlanner planner = new HubStopoverPlanner(energyCalc, bridge);
        RelayAssignmentOptimizer relayOptimizer = new RelayAssignmentOptimizer(energyCalc);
        ObjectProvider<MissionExecutionLegRepository> legProvider = providerOf(legRepository);
        ObjectProvider<HubClientService> hubProvider = providerOf(hubClientService);
        ObjectProvider<AirspaceClientService> airspaceProvider = providerOf(airspaceClientService);
        ObjectProvider<TransactionTemplate> noTx = providerOf(null);

        MissionPlanningUseCase planning = new MissionPlanningUseCase(
                missionRepository, waypointRepository, droneClientService, fleetScoringService,
                hubProvider, airspaceProvider, splitter, planner, bridge);
        MissionDroneAssignmentCoordinator coordinator = new MissionDroneAssignmentCoordinator(
                droneClientService, fleetScoringService, splitter, relayOptimizer);
        MissionExecutionUseCase execution = new MissionExecutionUseCase(
                missionRepository, waypointRepository, executionRepository, executionMapper,
                droneClientService, flightCommandPort, legProvider, hubProvider,
                coordinator, splitter, energyCalc, planner, noTx);
        MissionExecutionQueryUseCase query = new MissionExecutionQueryUseCase(
                executionRepository, legProvider, executionMapper);
        MissionExecutionControlUseCase control = new MissionExecutionControlUseCase(
                missionRepository, executionRepository, executionMapper, droneClientService,
                flightCommandPort, legProvider, noTx);
        MissionLegRecoveryUseCase recovery = new MissionLegRecoveryUseCase(
                missionRepository, waypointRepository, executionRepository, executionMapper,
                droneClientService, flightCommandPort, legProvider, hubProvider, splitter, noTx);
        MissionFlightLifecycleUseCase lifecycle = new MissionFlightLifecycleUseCase(
                missionRepository, executionRepository, legProvider, flightCommandPort, noTx);
        return new MissionExecutionServiceImpl(planning, execution, query, control, recovery, lifecycle);
    }

    private static <T> ObjectProvider<T> providerOf(T instance) {
        return new ObjectProvider<>() {
            @Override
            public T getObject() { return instance; }
            @Override
            public T getObject(Object... args) { return instance; }
            @Override
            public T getIfAvailable() { return instance; }
            @Override
            public T getIfUnique() { return instance; }
            @Override
            public Iterator<T> iterator() {
                return instance != null ? List.of(instance).iterator() : List.<T>of().iterator();
            }
        };
    }
}
