package com.utm.flightops.mission.domain.model;

import java.util.List;
import java.util.Map;

public record RoutePlanDomainResult(
        List<MissionWaypointNode> plannedWaypoints,
        int insertedHubCount,
        Map<String, MissionHubNode> enrichedHubMap,
        List<String> notes
) {
}
