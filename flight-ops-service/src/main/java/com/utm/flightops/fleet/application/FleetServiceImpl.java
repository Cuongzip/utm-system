package com.utm.flightops.fleet.application;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.fleet.api.viewmodel.assignment.AssignDronePostVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.AssignmentResultVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.FleetAssignmentVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.RejectAssignmentPostVm;
import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigPostVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigPutVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigurationVm;
import com.utm.flightops.fleet.api.viewmodel.overview.DroneAvailabilityVm;
import com.utm.flightops.fleet.api.viewmodel.overview.FleetOverviewVm;
import com.utm.flightops.fleet.api.viewmodel.overview.HubFleetStatusVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.ApproveRebalancingPostVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.CancelRebalancingPostVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.CreateRebalancingPostVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.RebalancingRecommendationVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.RebalancingTaskVm;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class FleetServiceImpl implements FleetService {

    private final FleetOverviewUseCase overviewUseCase;
    private final FleetAssignmentUseCase assignmentUseCase;
    private final FleetRebalancingAnalysisUseCase rebalancingAnalysisUseCase;
    private final FleetRebalancingUseCase rebalancingUseCase;
    private final FleetConfigUseCase configUseCase;

    public FleetServiceImpl(
            FleetOverviewUseCase overviewUseCase,
            FleetAssignmentUseCase assignmentUseCase,
            FleetRebalancingAnalysisUseCase rebalancingAnalysisUseCase,
            FleetRebalancingUseCase rebalancingUseCase,
            FleetConfigUseCase configUseCase) {
        this.overviewUseCase = overviewUseCase;
        this.assignmentUseCase = assignmentUseCase;
        this.rebalancingAnalysisUseCase = rebalancingAnalysisUseCase;
        this.rebalancingUseCase = rebalancingUseCase;
        this.configUseCase = configUseCase;
    }

    @Override
    public FleetOverviewVm getFleetOverview() {
        return overviewUseCase.getFleetOverview();
    }

    @Override
    public HubFleetStatusVm getHubStatus(String hubId) {
        return overviewUseCase.getHubStatus(hubId);
    }

    @Override
    public List<DroneClientVm> getDronesAtHub(String hubId) {
        return overviewUseCase.getDronesAtHub(hubId);
    }

    @Override
    public List<DroneAvailabilityVm> getAvailableDrones(String hubId) {
        return overviewUseCase.getAvailableDrones(hubId);
    }

    @Override
    public AssignmentResultVm assignDrone(AssignDronePostVm postVm) {
        return assignmentUseCase.assignDrone(postVm);
    }

    @Override
    public FleetAssignmentVm acceptAssignment(String id) {
        return assignmentUseCase.acceptAssignment(id);
    }

    @Override
    public FleetAssignmentVm rejectAssignment(String id, RejectAssignmentPostVm postVm) {
        return assignmentUseCase.rejectAssignment(id, postVm);
    }

    @Override
    public List<FleetAssignmentVm> getAssignmentHistory(String missionId) {
        return assignmentUseCase.getAssignmentHistory(missionId);
    }

    @Override
    public List<RebalancingRecommendationVm> analyzeRebalancingNeeds() {
        return rebalancingAnalysisUseCase.analyzeRebalancingNeeds();
    }

    @Override
    public List<RebalancingTaskVm> getPendingRebalancingTasks() {
        return rebalancingUseCase.getPendingRebalancingTasks();
    }

    @Override
    public List<RebalancingTaskVm> getActiveRebalancingTasks() {
        return rebalancingUseCase.getActiveRebalancingTasks();
    }

    @Override
    public List<RebalancingTaskVm> getRebalancingHistory(int limit, int offset) {
        return rebalancingUseCase.getRebalancingHistory(limit, offset);
    }

    @Override
    public RebalancingTaskVm createRebalancingTask(CreateRebalancingPostVm postVm) {
        return rebalancingUseCase.createRebalancingTask(postVm);
    }

    @Override
    public RebalancingTaskVm approveRebalancingTask(String id, ApproveRebalancingPostVm postVm) {
        return rebalancingUseCase.approveRebalancingTask(id, postVm);
    }

    @Override
    public RebalancingTaskVm executeRebalancingTask(String id) {
        return rebalancingUseCase.executeRebalancingTask(id);
    }

    @Override
    public RebalancingTaskVm cancelRebalancingTask(String id, CancelRebalancingPostVm postVm) {
        return rebalancingUseCase.cancelRebalancingTask(id, postVm);
    }

    @Override
    public RebalancingTaskVm completeRebalancingTask(String id) {
        return rebalancingUseCase.completeRebalancingTask(id);
    }

    @Override
    public FleetConfigurationVm getActiveConfig() {
        return configUseCase.getActiveConfig();
    }

    @Override
    public List<FleetConfigurationVm> getAllConfigs() {
        return configUseCase.getAllConfigs();
    }

    @Override
    public FleetConfigurationVm getConfigById(String id) {
        return configUseCase.getConfigById(id);
    }

    @Override
    public FleetConfigurationVm createConfig(FleetConfigPostVm postVm) {
        return configUseCase.createConfig(postVm);
    }

    @Override
    public FleetConfigurationVm updateConfig(String id, FleetConfigPutVm putVm) {
        return configUseCase.updateConfig(id, putVm);
    }

    @Override
    public FleetConfigurationVm activateConfig(String id) {
        return configUseCase.activateConfig(id);
    }

    @Override
    public void handleFlightLifecycleEvent(FlightLifecycleEvent event) {
        rebalancingUseCase.handleFlightLifecycleEvent(event);
    }
}
