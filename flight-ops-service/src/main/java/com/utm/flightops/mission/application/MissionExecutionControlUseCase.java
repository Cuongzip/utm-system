package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionAbortPostVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionVm;
import com.utm.flightops.mission.domain.model.ExecutionStatus;
import com.utm.flightops.mission.domain.model.LegStatus;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.flight.api.FlightCommandPort;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;
import com.utm.flightops.mission.infrastructure.mapper.MissionExecutionMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecution;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecutionLeg;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionLegRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@Slf4j
public class MissionExecutionControlUseCase {

    private final MissionRepository missionRepository;
    private final MissionExecutionRepository missionExecutionRepository;
    private final MissionExecutionMapper missionExecutionMapper;
    private final DroneClientService droneClientService;
    private final FlightCommandPort flightCommandPort;
    private final MissionExecutionLegRepository missionExecutionLegRepository;
    private final TransactionTemplate transactionTemplate;

    public MissionExecutionControlUseCase(
            MissionRepository missionRepository,
            MissionExecutionRepository missionExecutionRepository,
            MissionExecutionMapper missionExecutionMapper,
            DroneClientService droneClientService,
            FlightCommandPort flightCommandPort,
            ObjectProvider<MissionExecutionLegRepository> legRepositoryProvider,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.missionRepository = missionRepository;
        this.missionExecutionRepository = missionExecutionRepository;
        this.missionExecutionMapper = missionExecutionMapper;
        this.droneClientService = droneClientService;
        this.flightCommandPort = flightCommandPort;
        this.missionExecutionLegRepository = legRepositoryProvider.getIfAvailable();
        this.transactionTemplate = transactionTemplateProvider.getIfAvailable();
    }

    public MissionExecutionVm pauseExecution(String executionId) {
        return togglePauseResume(executionId, true);
    }

    public MissionExecutionVm resumeExecution(String executionId) {
        return togglePauseResume(executionId, false);
    }

    public MissionExecutionVm abortExecution(String executionId, MissionExecutionAbortPostVm abortVm) {
        String reason = (abortVm != null && abortVm.reason() != null && !abortVm.reason().isBlank())
                ? abortVm.reason().trim() : "Aborted by operator";
        record AbortPlan(MissionExecutionVm vm, List<String> flightIdsToAbort) {}

        // Commit ABORTED state before HTTP abortFlight so returning Kafka events cannot deadlock on row locks.
        AbortPlan plan = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            MissionExecution execution = MissionExecutionSupport.lockExecution(missionExecutionRepository, executionId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId));
            if (execution.getStatus() == ExecutionStatus.COMPLETED || execution.getStatus() == ExecutionStatus.ABORTED) {
                throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE,
                        "Cannot abort an already completed or aborted execution");
            }
            List<MissionExecutionLeg> legs = missionExecutionLegRepository != null
                    ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId) : List.of();
            List<String> flightIds = new ArrayList<>();
            for (MissionExecutionLeg leg : legs) {
                if (leg.getStatus() == LegStatus.PLANNED || leg.getStatus() == LegStatus.AUTHORIZED
                        || leg.getStatus() == LegStatus.ACTIVE || leg.getStatus() == LegStatus.DIVERTED) {
                    if (leg.getFlightId() != null && !leg.getFlightId().isBlank()) {
                        flightIds.add(leg.getFlightId());
                    }
                    leg.setStatus(leg.getStatus() == LegStatus.ACTIVE || leg.getStatus() == LegStatus.DIVERTED
                            ? LegStatus.EMERGENCY_LANDING : LegStatus.CANCELLED);
                    if (missionExecutionLegRepository != null) {
                        missionExecutionLegRepository.save(leg);
                    }
                }
            }
            execution.setStatus(ExecutionStatus.ABORTED);
            execution.setAbortReason(reason);
            execution.setCompletedAt(ZonedDateTime.now());
            missionExecutionRepository.saveAndFlush(execution);
            missionRepository.findById(execution.getMissionId()).ifPresent(mission -> {
                mission.setStatus(MissionStatus.ABORTED);
                missionRepository.saveAndFlush(mission);
            });
            log.warn("Aborted mission execution {} (mission {}): {}", executionId, execution.getMissionId(), reason);
            return new AbortPlan(MissionExecutionSupport.toExecutionVm(execution, legs, missionExecutionMapper), flightIds);
        });

        for (String flightId : plan.flightIdsToAbort()) {
            flightCommandPort.abortFlight(flightId, reason);
        }
        return plan.vm();
    }

    private MissionExecutionVm togglePauseResume(String executionId, boolean pause) {
        record DroneCmd(String droneId, String flightId) {}
        record TogglePlan(MissionExecutionVm vm, List<DroneCmd> commands) {}
        TogglePlan plan = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            MissionExecution exec = MissionExecutionSupport.lockExecution(missionExecutionRepository, executionId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId));
            ExecutionStatus expected = pause ? ExecutionStatus.IN_PROGRESS : ExecutionStatus.PAUSED;
            if (exec.getStatus() != expected) {
                throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE,
                        pause ? "Only IN_PROGRESS executions can be paused" : "Only PAUSED executions can be resumed");
            }
            List<MissionExecutionLeg> legs = missionExecutionLegRepository != null
                    ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId) : List.of();
            List<DroneCmd> cmds = new ArrayList<>();
            for (MissionExecutionLeg leg : legs) {
                if (leg.getStatus() == LegStatus.ACTIVE && leg.getDroneId() != null) {
                    cmds.add(new DroneCmd(leg.getDroneId(), leg.getFlightId()));
                }
            }
            exec.setStatus(pause ? ExecutionStatus.PAUSED : ExecutionStatus.IN_PROGRESS);
            exec.setPausedAt(pause ? ZonedDateTime.now() : null);
            missionExecutionRepository.saveAndFlush(exec);
            missionRepository.findById(exec.getMissionId()).ifPresent(m -> {
                m.setStatus(pause ? MissionStatus.PAUSED : MissionStatus.EXECUTING);
                missionRepository.saveAndFlush(m);
            });
            return new TogglePlan(MissionExecutionSupport.toExecutionVm(exec, legs, missionExecutionMapper), cmds);
        });
        String cmdType = pause ? "HOVER" : "RESUME";
        String payload = pause ? "{\"reason\":\"Mission execution paused by operator\"}"
                : "{\"reason\":\"Mission execution resumed by operator\"}";
        for (DroneCmd cmd : plan.commands()) {
            droneClientService.sendDroneCommand(cmd.droneId(), cmdType, cmd.flightId(), payload);
        }
        return plan.vm();
    }
}
