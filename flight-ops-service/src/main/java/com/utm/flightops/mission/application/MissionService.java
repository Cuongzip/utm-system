package com.utm.flightops.mission.application;

import com.utm.flightops.mission.api.viewmodel.mission.MissionListVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPostVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPutVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;

public interface MissionService {

    MissionVm createMission(MissionPostVm postVm);

    default MissionListVm getMissions(String status, String departureHubId, String arrivalHubId, String scheduleType,
            Integer limit, Integer offset) {
        return getMissions(status, departureHubId, arrivalHubId, null, scheduleType, limit, offset);
    }

    MissionListVm getMissions(String status, String departureHubId, String arrivalHubId, String droneId,
            String scheduleType, Integer limit, Integer offset);

    MissionVm getMissionById(String id);

    MissionVm updateMission(String id, MissionPutVm putVm);

    void deleteMission(String id);

    MissionVm duplicateMission(String id);

    MissionVm scheduleMission(String id);

    MissionVm unscheduleMission(String id);
}
