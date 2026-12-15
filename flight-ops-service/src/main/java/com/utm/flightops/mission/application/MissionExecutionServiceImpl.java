package com.utm.flightops.mission.application;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutePostVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionAbortPostVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionPlanVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionReassignLegPostVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionResultVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionVm;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class MissionExecutionServiceImpl implements MissionExecutionService {

    private final MissionPlanningUseCase planningUseCase;
    private final MissionExecutionUseCase executionUseCase;
    private final MissionExecutionQueryUseCase queryUseCase;
    private final MissionExecutionControlUseCase controlUseCase;
    private final MissionLegRecoveryUseCase recoveryUseCase;
    private final MissionFlightLifecycleUseCase lifecycleUseCase;

    public MissionExecutionServiceImpl(
            MissionPlanningUseCase planningUseCase,
            MissionExecutionUseCase executionUseCase,
            MissionExecutionQueryUseCase queryUseCase,
            MissionExecutionControlUseCase controlUseCase,
            MissionLegRecoveryUseCase recoveryUseCase,
            MissionFlightLifecycleUseCase lifecycleUseCase) {
        this.planningUseCase = planningUseCase;
        this.executionUseCase = executionUseCase;
        this.queryUseCase = queryUseCase;
        this.controlUseCase = controlUseCase;
        this.recoveryUseCase = recoveryUseCase;
        this.lifecycleUseCase = lifecycleUseCase;
    }

    @Override
    public MissionExecutionPlanVm getExecutionPlan(String missionId) {
        return planningUseCase.getExecutionPlan(missionId, false);
    }

    @Override
    public MissionExecutionPlanVm getExecutionPlan(String missionId, boolean autoSplitByRange) {
        return planningUseCase.getExecutionPlan(missionId, autoSplitByRange);
    }

    @Override
    public MissionExecutionResultVm executeMission(String missionId, MissionExecutePostVm postVm) {
        return executionUseCase.executeMission(missionId, postVm);
    }

    public MissionExecutionResultVm executeScheduledMission(String missionId, String pilotId) {
        return executionUseCase.executeScheduledMission(missionId, null, pilotId);
    }

    @Override
    public MissionExecutionResultVm executeScheduledMission(String missionId, String droneId, String pilotId) {
        return executionUseCase.executeScheduledMission(missionId, droneId, pilotId);
    }

    @Override
    public MissionExecutionVm getExecutionById(String id) {
        return queryUseCase.getExecutionById(id);
    }

    @Override
    public List<MissionExecutionVm> getExecutionsByMissionId(String missionId) {
        return queryUseCase.getExecutionsByMissionId(missionId);
    }

    @Override
    public MissionExecutionVm pauseExecution(String executionId) {
        return controlUseCase.pauseExecution(executionId);
    }

    @Override
    public MissionExecutionVm resumeExecution(String executionId) {
        return controlUseCase.resumeExecution(executionId);
    }

    @Override
    public MissionExecutionVm abortExecution(String executionId, MissionExecutionAbortPostVm abortVm) {
        return controlUseCase.abortExecution(executionId, abortVm);
    }

    @Override
    public MissionExecutionVm reassignLegDrone(
            String executionId, int legIndex, MissionExecutionReassignLegPostVm reassignVm) {
        return recoveryUseCase.reassignLegDrone(executionId, legIndex, reassignVm);
    }

    @Override
    public void handleFlightLifecycleEvent(FlightLifecycleEvent event) {
        lifecycleUseCase.handleFlightLifecycleEvent(event);
    }
}
