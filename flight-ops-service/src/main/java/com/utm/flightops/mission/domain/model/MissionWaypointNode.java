package com.utm.flightops.mission.domain.model;

import java.util.Map;

public record MissionWaypointNode(
        String id,
        Integer sequence,
        String name,
        WaypointType waypointType,
        Double latitude,
        Double longitude,
        Double altitude,
        Double speedToWaypoint,
        Double headingAtWaypoint,
        Double turnRadius,
        Boolean waitForConfirmation,
        String hubId,
        StopoverType stopoverType,
        Integer groundTimeMinutes,
        Double payloadDeltaKg,
        Integer hoverDurationSec,
        Map<String, Object> actions,
        Map<String, Object> conditions
) {

    public boolean isHubNode() {
        boolean hasHub = hubId != null && !hubId.isBlank();
        if (!hasHub) {
            return false;
        }
        if (waypointType == WaypointType.HUB) {
            return true;
        }
        return stopoverType != null && stopoverType != StopoverType.NONE;
    }

    public boolean isHubStopover() {
        return isHubNode() && stopoverType != null && stopoverType != StopoverType.NONE;
    }

    public MissionWaypointNode withSequence(int nextSequence) {
        return new MissionWaypointNode(
                id, nextSequence, name, waypointType, latitude, longitude, altitude,
                speedToWaypoint, headingAtWaypoint, turnRadius, waitForConfirmation,
                hubId, stopoverType, groundTimeMinutes, payloadDeltaKg, hoverDurationSec,
                actions, conditions);
    }

    public MissionWaypointNode withUpgradedStopover(StopoverType newStopoverType, int newGroundTimeMinutes) {
        return new MissionWaypointNode(
                id, sequence, name, waypointType, latitude, longitude, altitude,
                speedToWaypoint, headingAtWaypoint, turnRadius, waitForConfirmation,
                hubId, newStopoverType, newGroundTimeMinutes, payloadDeltaKg, hoverDurationSec,
                actions, conditions);
    }
}
