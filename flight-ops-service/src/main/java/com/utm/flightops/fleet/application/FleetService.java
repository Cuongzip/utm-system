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

import java.util.List;

public interface FleetService {

    FleetOverviewVm getFleetOverview();

    HubFleetStatusVm getHubStatus(String hubId);

    List<DroneClientVm> getDronesAtHub(String hubId);

    List<DroneAvailabilityVm> getAvailableDrones(String hubId);

    AssignmentResultVm assignDrone(AssignDronePostVm postVm);

    FleetAssignmentVm acceptAssignment(String id);

    FleetAssignmentVm rejectAssignment(String id, RejectAssignmentPostVm postVm);

    List<FleetAssignmentVm> getAssignmentHistory(String missionId);

    List<RebalancingRecommendationVm> analyzeRebalancingNeeds();

    List<RebalancingTaskVm> getPendingRebalancingTasks();

    List<RebalancingTaskVm> getActiveRebalancingTasks();

    List<RebalancingTaskVm> getRebalancingHistory(int limit, int offset);

    RebalancingTaskVm createRebalancingTask(CreateRebalancingPostVm postVm);

    RebalancingTaskVm approveRebalancingTask(String id, ApproveRebalancingPostVm postVm);

    RebalancingTaskVm executeRebalancingTask(String id);

    RebalancingTaskVm cancelRebalancingTask(String id, CancelRebalancingPostVm postVm);

    RebalancingTaskVm completeRebalancingTask(String id);

    FleetConfigurationVm getActiveConfig();

    List<FleetConfigurationVm> getAllConfigs();

    FleetConfigurationVm getConfigById(String id);

    FleetConfigurationVm createConfig(FleetConfigPostVm postVm);

    FleetConfigurationVm updateConfig(String id, FleetConfigPutVm putVm);

    FleetConfigurationVm activateConfig(String id);

    void handleFlightLifecycleEvent(FlightLifecycleEvent event);
}
