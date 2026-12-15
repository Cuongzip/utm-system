package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionVm;
import com.utm.flightops.mission.infrastructure.mapper.MissionExecutionMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecution;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecutionLeg;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionLegRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Service
public class MissionExecutionQueryUseCase {

    private final MissionExecutionRepository missionExecutionRepository;
    private final MissionExecutionLegRepository missionExecutionLegRepository;
    private final MissionExecutionMapper missionExecutionMapper;

    public MissionExecutionQueryUseCase(
            MissionExecutionRepository missionExecutionRepository,
            ObjectProvider<MissionExecutionLegRepository> legRepositoryProvider,
            MissionExecutionMapper missionExecutionMapper) {
        this.missionExecutionRepository = missionExecutionRepository;
        this.missionExecutionLegRepository = legRepositoryProvider.getIfAvailable();
        this.missionExecutionMapper = missionExecutionMapper;
    }

    @Transactional(readOnly = true)
    public MissionExecutionVm getExecutionById(String id) {
        MissionExecution execution = missionExecutionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", id));
        List<MissionExecutionLeg> legs = missionExecutionLegRepository != null
                ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(id) : List.of();
        return MissionExecutionSupport.toExecutionVm(execution, legs, missionExecutionMapper);
    }

    @Transactional(readOnly = true)
    public List<MissionExecutionVm> getExecutionsByMissionId(String missionId) {
        List<MissionExecution> executions = missionExecutionRepository.findByMissionIdOrderByStartedAtDesc(missionId);
        if (executions == null || executions.isEmpty()) {
            return List.of();
        }
        if (missionExecutionLegRepository == null) {
            return missionExecutionMapper.toVmList(executions);
        }
        List<String> executionIds = executions.stream().map(MissionExecution::getId).filter(Objects::nonNull).toList();
        Map<String, List<MissionExecutionLeg>> legsByExec = new HashMap<>();
        if (!executionIds.isEmpty()) {
            List<MissionExecutionLeg> allLegs = missionExecutionLegRepository
                    .findByExecutionIdInOrderByExecutionIdAscLegIndexAsc(executionIds);
            if (allLegs != null) {
                for (MissionExecutionLeg leg : allLegs) {
                    if (leg != null && leg.getExecutionId() != null) {
                        legsByExec.computeIfAbsent(leg.getExecutionId(), k -> new ArrayList<>()).add(leg);
                    }
                }
            }
        }
        return executions.stream()
                .map(exec -> MissionExecutionSupport.toExecutionVm(
                        exec, legsByExec.getOrDefault(exec.getId(), List.of()), missionExecutionMapper))
                .toList();
    }
}
