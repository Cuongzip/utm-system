package com.utm.flightops.fleet.application;

import com.utm.flightops.fleet.domain.engine.RebalancingOptimizer;
import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.infrastructure.client.FleetInteropClientService;
import com.utm.flightops.fleet.infrastructure.concurrency.FleetAsyncExecutor;
import com.utm.flightops.fleet.infrastructure.mapper.FleetMapper;
import com.utm.flightops.fleet.infrastructure.persistence.repository.FleetAssignmentRepository;
import com.utm.flightops.fleet.infrastructure.persistence.repository.FleetConfigurationRepository;
import com.utm.flightops.fleet.infrastructure.persistence.repository.RebalancingTaskRepository;

final class FleetServiceTestAssembler {

    private FleetServiceTestAssembler() {
    }

    static FleetServiceImpl assemble(
            FleetConfigurationRepository configRepository,
            FleetAssignmentRepository assignmentRepository,
            RebalancingTaskRepository rebalancingRepository,
            FleetInteropClientService interopClient,
            FleetMapper fleetMapper) {
        UnifiedDroneScoringEngine unifiedEngine = new UnifiedDroneScoringEngine();
        ScoringEngineService scoringEngineService = new ScoringEngineService(unifiedEngine);
        RebalancingOptimizer optimizer = new RebalancingOptimizer(unifiedEngine);
        FleetAsyncExecutor asyncExecutor = new FleetAsyncExecutor(interopClient);

        FleetConfigUseCase configUseCase = new FleetConfigUseCase(configRepository, fleetMapper, unifiedEngine);
        FleetOverviewUseCase overviewUseCase = new FleetOverviewUseCase(interopClient, asyncExecutor, unifiedEngine);
        FleetAssignmentUseCase assignmentUseCase = new FleetAssignmentUseCase(
                assignmentRepository, rebalancingRepository, scoringEngineService, unifiedEngine,
                interopClient, asyncExecutor, overviewUseCase, configUseCase, fleetMapper, null);
        FleetRebalancingAnalysisUseCase analysisUseCase = new FleetRebalancingAnalysisUseCase(
                rebalancingRepository, interopClient, asyncExecutor, overviewUseCase, configUseCase,
                unifiedEngine, optimizer, null);
        FleetRebalancingUseCase rebalancingUseCase = new FleetRebalancingUseCase(
                rebalancingRepository, interopClient, configUseCase, fleetMapper, null);
        return new FleetServiceImpl(
                overviewUseCase, assignmentUseCase, analysisUseCase, rebalancingUseCase, configUseCase);
    }
}
