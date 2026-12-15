package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class RelayScheduleValidator {

    private RelayScheduleValidator() {
    }

    static void validatePinnedSchedule(
            List<PlannedLegSpec> legs, Map<Integer, String> explicit, Map<String, MissionHubNode> hubNodes,
            ZonedDateTime initialDepartureTime, Map<String, DroneBriefVm> droneCatalog,
            ZonedDateTime[] legDepTimes, ZonedDateTime[] legReadyAfter,
            DroneClientService droneClientService, MultiLegRouteSplitter routeSplitter) {
        ZonedDateTime cursorTime = initialDepartureTime;
        Map<String, String> projectedHub = new HashMap<>();
        Map<String, ZonedDateTime> busyUntilMap = new HashMap<>();
        for (int i = 0; i < legs.size(); i++) {
            PlannedLegSpec leg = legs.get(i);
            String pinnedId = explicit.get(leg.legIndex());
            DroneBriefVm pinnedDrone = pinnedId != null
                    ? validatePinnedLegDrone(pinnedId, leg, i == 0, cursorTime, projectedHub, busyUntilMap,
                            droneCatalog, droneClientService)
                    : null;
            cursorTime = advanceLegTiming(leg, pinnedId, pinnedDrone, hubNodes, cursorTime,
                    projectedHub, busyUntilMap, legDepTimes, legReadyAfter, i, routeSplitter);
        }
    }

    static MissionDroneAssignmentCoordinator.ResolvedAssignments resolveAllExplicit(
            List<PlannedLegSpec> legs, Map<Integer, String> explicit, Map<String, MissionHubNode> hubNodes,
            ZonedDateTime initialDepartureTime, Map<String, DroneBriefVm> droneCatalog,
            DroneClientService droneClientService, MultiLegRouteSplitter routeSplitter) {
        Map<Integer, String> assignments = new HashMap<>();
        Map<Integer, DroneBriefVm> drones = new HashMap<>();
        Map<String, String> projectedHub = new HashMap<>();
        Map<String, ZonedDateTime> busyUntilMap = new HashMap<>();
        ZonedDateTime cursorTime = initialDepartureTime;
        for (int i = 0; i < legs.size(); i++) {
            PlannedLegSpec leg = legs.get(i);
            String droneId = explicit.get(leg.legIndex());
            DroneBriefVm selected = validatePinnedLegDrone(
                    droneId, leg, true, cursorTime, projectedHub, busyUntilMap, droneCatalog, droneClientService);
            cursorTime = advanceLegTiming(leg, droneId, selected, hubNodes, cursorTime,
                    projectedHub, busyUntilMap, null, null, i, routeSplitter);
            assignments.put(leg.legIndex(), droneId);
            drones.put(leg.legIndex(), selected);
        }
        return new MissionDroneAssignmentCoordinator.ResolvedAssignments(assignments, drones);
    }

    private static DroneBriefVm validatePinnedLegDrone(
            String droneId, PlannedLegSpec leg, boolean enforceCurrentHubWhenFirst, ZonedDateTime cursorTime,
            Map<String, String> projectedHub, Map<String, ZonedDateTime> busyUntilMap,
            Map<String, DroneBriefVm> droneCatalog, DroneClientService droneClientService) {
        DroneBriefVm drone = fetchAndCacheDrone(droneId, droneCatalog, droneClientService);
        MissionExecutionSupport.validateDroneAvailability(drone, droneId, leg.payloadWeightKg());
        String prevHub = projectedHub.get(droneId);
        String effectiveHub = prevHub != null ? prevHub : (enforceCurrentHubWhenFirst ? drone.currentHubId() : null);
        if (effectiveHub != null && !effectiveHub.isBlank()
                && leg.departureHubId() != null && !leg.departureHubId().equals(effectiveHub)) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                    "droneHubId", effectiveHub, "departureHubId", leg.departureHubId());
        }
        ZonedDateTime busyUntil = busyUntilMap.get(droneId);
        if (busyUntil != null && busyUntil.isAfter(cursorTime)) {
            throw new BadRequestException(MessageCode.DRONE_SCHEDULE_CONFLICT, "droneId", droneId);
        }
        return drone;
    }

    private static ZonedDateTime advanceLegTiming(
            PlannedLegSpec leg, String droneId, DroneBriefVm drone, Map<String, MissionHubNode> hubNodes,
            ZonedDateTime cursorTime, Map<String, String> projectedHub, Map<String, ZonedDateTime> busyUntilMap,
            ZonedDateTime[] legDepTimes, ZonedDateTime[] legReadyAfter, int index, MultiLegRouteSplitter routeSplitter) {
        long durSec = routeSplitter.computeLegDurationSeconds(
                MissionDomainMapper.toLegDomain(leg), MissionDomainMapper.toDroneProfile(drone), hubNodes);
        int turnaroundMin = leg.stopoverType() == StopoverType.NONE ? 0 : Math.max(0, leg.groundTimeMinutes());
        ZonedDateTime readyAfter = cursorTime.plusSeconds(durSec).plusMinutes(turnaroundMin);
        if (legDepTimes != null && legReadyAfter != null) {
            legDepTimes[index] = cursorTime;
            legReadyAfter[index] = readyAfter;
        }
        if (droneId != null) {
            projectedHub.put(droneId, leg.arrivalHubId());
            busyUntilMap.put(droneId, readyAfter);
        }
        return readyAfter;
    }

    private static DroneBriefVm fetchAndCacheDrone(
            String droneId, Map<String, DroneBriefVm> droneCatalog, DroneClientService droneClientService) {
        DroneBriefVm cached = droneCatalog.get(droneId);
        if (cached != null) {
            return cached;
        }
        DroneBriefVm fetched = droneClientService.getDroneById(droneId)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", droneId));
        droneCatalog.put(droneId, fetched);
        return fetched;
    }
}
