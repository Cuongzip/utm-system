package com.utm.flightops.mission.application;

import com.utm.flightops.mission.api.viewmodel.waypoint.AutoPlanHubsRequestVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.AutoPlanHubsResultVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointPostVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointPutVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointReorderVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointVm;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class WaypointServiceImpl implements WaypointService {

    private final WaypointCrudUseCase waypointCrudUseCase;
    private final WaypointUpdateReorderUseCase waypointUpdateReorderUseCase;
    private final WaypointAutoPlanUseCase waypointAutoPlanUseCase;

    public WaypointServiceImpl(
            WaypointCrudUseCase waypointCrudUseCase,
            WaypointUpdateReorderUseCase waypointUpdateReorderUseCase,
            WaypointAutoPlanUseCase waypointAutoPlanUseCase) {
        this.waypointCrudUseCase = waypointCrudUseCase;
        this.waypointUpdateReorderUseCase = waypointUpdateReorderUseCase;
        this.waypointAutoPlanUseCase = waypointAutoPlanUseCase;
    }

    @Override
    public WaypointVm addWaypoint(String missionId, WaypointPostVm postVm) {
        return waypointCrudUseCase.addWaypoint(missionId, postVm);
    }

    @Override
    public List<WaypointVm> getWaypoints(String missionId) {
        return waypointCrudUseCase.getWaypoints(missionId);
    }

    @Override
    public WaypointVm updateWaypoint(String missionId, String waypointId, WaypointPutVm putVm) {
        return waypointUpdateReorderUseCase.updateWaypoint(missionId, waypointId, putVm);
    }

    @Override
    public void deleteWaypoint(String missionId, String waypointId) {
        waypointCrudUseCase.deleteWaypoint(missionId, waypointId);
    }

    @Override
    public List<WaypointVm> reorderWaypoints(String missionId, WaypointReorderVm reorderVm) {
        return waypointUpdateReorderUseCase.reorderWaypoints(missionId, reorderVm);
    }

    @Override
    public AutoPlanHubsResultVm autoPlanHubs(String missionId, AutoPlanHubsRequestVm requestVm) {
        return waypointAutoPlanUseCase.autoPlanHubs(missionId, requestVm);
    }
}
