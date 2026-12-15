package com.utm.flightops.mission.application;

import com.utm.flightops.mission.api.viewmodel.mission.MissionListVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPostVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPutVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;
import org.springframework.stereotype.Service;

@Service
public class MissionServiceImpl implements MissionService {

    private final MissionCrudUseCase missionCrudUseCase;
    private final MissionLifecycleUseCase missionLifecycleUseCase;

    public MissionServiceImpl(
            MissionCrudUseCase missionCrudUseCase,
            MissionLifecycleUseCase missionLifecycleUseCase) {
        this.missionCrudUseCase = missionCrudUseCase;
        this.missionLifecycleUseCase = missionLifecycleUseCase;
    }

    @Override
    public MissionVm createMission(MissionPostVm postVm) {
        return missionCrudUseCase.createMission(postVm);
    }

    @Override
    public MissionListVm getMissions(String status, String departureHubId, String arrivalHubId,
            String scheduleType, Integer limit, Integer offset) {
        return missionCrudUseCase.getMissions(status, departureHubId, arrivalHubId, null, scheduleType, limit, offset);
    }

    @Override
    public MissionListVm getMissions(String status, String departureHubId, String arrivalHubId, String droneId,
            String scheduleType, Integer limit, Integer offset) {
        return missionCrudUseCase.getMissions(status, departureHubId, arrivalHubId, droneId, scheduleType, limit, offset);
    }

    @Override
    public MissionVm getMissionById(String id) {
        return missionCrudUseCase.getMissionById(id);
    }

    @Override
    public MissionVm updateMission(String id, MissionPutVm putVm) {
        return missionCrudUseCase.updateMission(id, putVm);
    }

    @Override
    public void deleteMission(String id) {
        missionCrudUseCase.deleteMission(id);
    }

    @Override
    public MissionVm scheduleMission(String id) {
        return missionLifecycleUseCase.scheduleMission(id);
    }

    @Override
    public MissionVm unscheduleMission(String id) {
        return missionLifecycleUseCase.unscheduleMission(id);
    }

    @Override
    public MissionVm duplicateMission(String id) {
        return missionLifecycleUseCase.duplicateMission(id);
    }
}
