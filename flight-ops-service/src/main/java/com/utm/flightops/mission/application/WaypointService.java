package com.utm.flightops.mission.application;

import com.utm.flightops.mission.api.viewmodel.waypoint.AutoPlanHubsRequestVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.AutoPlanHubsResultVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointPostVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointPutVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointReorderVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointVm;

import java.util.List;

public interface WaypointService {

    WaypointVm addWaypoint(String missionId, WaypointPostVm postVm);

    List<WaypointVm> getWaypoints(String missionId);

    WaypointVm updateWaypoint(String missionId, String waypointId, WaypointPutVm putVm);

    void deleteWaypoint(String missionId, String waypointId);

    List<WaypointVm> reorderWaypoints(String missionId, WaypointReorderVm reorderVm);

    AutoPlanHubsResultVm autoPlanHubs(String missionId, AutoPlanHubsRequestVm requestVm);
}
