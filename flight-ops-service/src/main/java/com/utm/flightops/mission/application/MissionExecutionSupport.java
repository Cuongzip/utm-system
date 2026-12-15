package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.flightops.flight.api.CreateFlightCommand;
import com.utm.flightops.flight.api.FlightBriefSummary;
import com.utm.flightops.flight.api.FlightWaypointInput;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.FlightBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionLegVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionVm;
import com.utm.flightops.mission.domain.engine.HubStopoverPlanner;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.FlightType;
import com.utm.flightops.mission.domain.model.LostC2LinkProcedure;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.MissionRouteUnreachableException;
import com.utm.flightops.mission.domain.model.OperationCategory;
import com.utm.flightops.mission.domain.model.RoutePlanDomainResult;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.domain.model.VisualLineOfSightMode;
import com.utm.flightops.mission.domain.model.WaypointType;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.mapper.MissionExecutionMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecution;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecutionLeg;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionRepository;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

final class MissionExecutionSupport {

    private MissionExecutionSupport() {
    }

    record LoadedHubs(Map<String, HubBriefVm> hubMap, List<HubBriefVm> activeHubs) {
    }

    record SplitWaypointsResult(List<Waypoint> plannedWaypoints, Map<String, HubBriefVm> enrichedHubMap) {
    }

    static SplitWaypointsResult splitWaypointsWithHubs(
            HubStopoverPlanner planner,
            Mission mission,
            List<Waypoint> waypoints,
            Map<String, HubBriefVm> hubMap,
            List<HubBriefVm> activeHubs,
            DroneBriefVm referenceDrone,
            StopoverType stopoverType) {
        RoutePlanDomainResult domainResult;
        try {
            domainResult = planner.planWaypointsWithHubs(
                    mission.getDepartureHubId(), mission.getArrivalHubId(), mission.getPayloadWeightKg(),
                    MissionDomainMapper.toWaypointNodes(waypoints),
                    MissionDomainMapper.toHubNodeMap(hubMap),
                    MissionDomainMapper.toHubNodes(activeHubs),
                    MissionDomainMapper.toDroneProfile(referenceDrone),
                    stopoverType, 1.0);
        } catch (MissionRouteUnreachableException ex) {
            throw new BadRequestException(
                    MessageCode.MISSION_SEGMENT_EXCEEDS_HUB_NETWORK_RANGE, "segment", ex.getSegmentDetail());
        }

        Map<String, HubBriefVm> originals = new LinkedHashMap<>(hubMap != null ? hubMap : Map.of());
        if (activeHubs != null) {
            for (HubBriefVm h : activeHubs) {
                if (h != null && h.id() != null) {
                    originals.putIfAbsent(h.id(), h);
                }
            }
        }
        Map<String, HubBriefVm> enriched = new LinkedHashMap<>();
        for (Map.Entry<String, MissionHubNode> e : domainResult.enrichedHubMap().entrySet()) {
            enriched.put(e.getKey(), MissionDomainMapper.toHubVm(e.getValue(), originals));
        }
        List<Waypoint> planned = domainResult.plannedWaypoints().stream()
                .map(node -> MissionDomainMapper.toWaypointEntity(mission, node))
                .toList();
        return new SplitWaypointsResult(planned, enriched);
    }

    static boolean isEmptySameHubLoop(Mission mission, List<Waypoint> waypoints) {
        if (mission == null || waypoints == null || mission.getDepartureHubId() == null) {
            return false;
        }
        if (!mission.getDepartureHubId().equals(mission.getArrivalHubId())) {
            return false;
        }
        return waypoints.size() <= 2
                && waypoints.stream().allMatch(w -> w.getWaypointType() == WaypointType.HUB
                        && (w.getStopoverType() == null || w.getStopoverType() == StopoverType.NONE));
    }

    static Optional<MissionExecution> lockExecution(MissionExecutionRepository repo, String executionId) {
        Optional<MissionExecution> locked = repo.findByIdForUpdate(executionId);
        return locked.isPresent() ? locked : repo.findById(executionId);
    }

    static void validateDroneAvailability(DroneBriefVm drone, String droneId, double requiredPayloadKg) {
        if (drone.status() != null && !"available".equalsIgnoreCase(drone.status())
                && !"idle".equalsIgnoreCase(drone.status())) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE, "registrationNumber",
                    drone.registrationNumber() != null ? drone.registrationNumber() : droneId);
        }
        if (drone.maxPayload() != null && drone.maxPayload() < requiredPayloadKg) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE,
                    "registrationNumber",
                    drone.registrationNumber() != null ? drone.registrationNumber() : droneId,
                    "reason",
                    String.format("Drone max payload (%.1f kg) is less than required payload (%.1f kg)",
                            drone.maxPayload(), requiredPayloadKg));
        }
    }

    static LoadedHubs loadMissionHubsAndActive(
            Mission mission, List<Waypoint> waypoints, HubClientService hubClientService) {
        if (hubClientService == null) {
            return new LoadedHubs(new HashMap<>(), List.of());
        }
        Set<String> hubIds = collectHubIds(mission, waypoints);
        List<HubBriefVm> allHubs = hubClientService.getAllHubs();
        if (allHubs == null || allHubs.isEmpty()) {
            return new LoadedHubs(new HashMap<>(), List.of());
        }
        Map<String, HubBriefVm> hubMap = new HashMap<>();
        List<HubBriefVm> activeHubs = new ArrayList<>();
        for (HubBriefVm hub : allHubs) {
            if (hub == null) {
                continue;
            }
            if (hub.id() != null && hubIds.contains(hub.id())) {
                hubMap.put(hub.id(), hub);
            }
            if (hub.isActive()) {
                activeHubs.add(hub);
            }
        }
        return new LoadedHubs(hubMap, activeHubs);
    }

    static Map<String, HubBriefVm> fetchRelevantHubs(
            Mission mission, List<Waypoint> waypoints, HubClientService hubClientService) {
        if (hubClientService == null) {
            return new HashMap<>();
        }
        return new HashMap<>(hubClientService.getHubsByIds(collectHubIds(mission, waypoints)));
    }

    static MissionExecutionVm toExecutionVm(
            MissionExecution execution, List<MissionExecutionLeg> legs, MissionExecutionMapper mapper) {
        if (legs != null && !legs.isEmpty()) {
            List<MissionExecutionLegVm> legVms = mapper.toLegVmList(legs);
            MissionExecutionVm enriched = mapper.toVm(execution, legVms != null ? legVms : List.of());
            if (enriched != null) {
                return enriched;
            }
        }
        return mapper.toVm(execution);
    }

    static Double extractCruisingAltitude(List<Waypoint> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return MultiLegRouteSplitter.DEFAULT_CRUISING_ALTITUDE_AGL;
        }
        return waypoints.stream()
                .map(Waypoint::getAltitude)
                .filter(Objects::nonNull)
                .filter(alt -> alt > 0.0)
                .mapToDouble(Double::doubleValue)
                .max()
                .orElse(MultiLegRouteSplitter.DEFAULT_CRUISING_ALTITUDE_AGL);
    }

    static FlightBriefVm toFlightBriefVm(FlightBriefSummary summary) {
        if (summary == null) {
            return null;
        }
        return new FlightBriefVm(
                summary.id(),
                summary.flightNumber(),
                summary.droneId(),
                summary.pilotId(),
                summary.status(),
                summary.authorizationStatus());
    }

    static FlightWaypointInput toFlightWaypointPayload(Waypoint wp) {
        Map<String, Object> actions = wp.getActions() != null ? new HashMap<>(wp.getActions()) : null;
        if (wp.getHoverDurationSec() != null && wp.getHoverDurationSec() > 0) {
            if (actions == null) {
                actions = new HashMap<>();
            }
            if (!actions.containsKey("durationS") && !actions.containsKey("hoverDurationSec")) {
                actions.put("durationS", wp.getHoverDurationSec());
            }
        }
        WaypointType wpType = wp.getWaypointType() != null ? wp.getWaypointType()
                : (wp.getHubId() != null && !wp.getHubId().isBlank() ? WaypointType.HUB : WaypointType.COORDINATE);
        return new FlightWaypointInput(
                wp.getSequence(), wp.getName(), wp.getLatitude(), wp.getLongitude(),
                wp.getAltitude() != null ? wp.getAltitude() : (wpType == WaypointType.HUB ? 0.0 : 50.0),
                actions, wp.getConditions(), wpType.getValue(), wp.getHubId(),
                wp.getStopoverType() != null ? wp.getStopoverType().getValue() : StopoverType.NONE.getValue(),
                wp.getSpeedToWaypoint(), wp.getHeadingAtWaypoint(), wp.getTurnRadius(),
                wp.getHoverDurationSec() != null ? wp.getHoverDurationSec() : 0,
                Boolean.TRUE.equals(wp.getWaitForConfirmation()),
                wp.getPayloadDeltaKg() != null ? wp.getPayloadDeltaKg() : 0.0);
    }

    static CreateFlightCommand createMissionProfileFlightCommand(
            Mission mission, String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, String executionId, List<FlightWaypointInput> waypoints,
            String missionId, Integer legIndex, Integer totalLegs, String dependsOnFlightId,
            Double payloadWeightKg, Double expectedInitialBatteryPct, Integer minimumTurnaroundMinutes,
            String arrivalStopoverType) {
        FlightType flightType = mission != null && mission.getFlightType() != null
                ? mission.getFlightType() : FlightType.DELIVERY;
        OperationCategory category = mission != null && mission.getOperationCategory() != null
                ? mission.getOperationCategory() : OperationCategory.SPECIFIC;
        VisualLineOfSightMode vlosMode = mission != null && mission.getVlosMode() != null
                ? mission.getVlosMode() : VisualLineOfSightMode.BVLOS;
        LostC2LinkProcedure lostC2 = mission != null && mission.getLostC2LinkProcedure() != null
                ? mission.getLostC2LinkProcedure() : LostC2LinkProcedure.RETURN_TO_HOME;
        boolean specialOp = (mission != null && Boolean.TRUE.equals(mission.getSpecialOperation()))
                || flightType == FlightType.EMERGENCY;
        int rawPriority = mission != null && mission.getPriority() != null ? mission.getPriority() : 0;
        int priority = specialOp ? Math.max(100, rawPriority) : Math.max(0, Math.min(100, rawPriority));

        return new CreateFlightCommand(
                flightNumber, droneId, departureHubId, arrivalHubId, pilotId,
                scheduledDeparture, scheduledArrival, cruisingAltitudeM, notes, executionId, null, waypoints,
                missionId, legIndex, totalLegs, dependsOnFlightId, payloadWeightKg,
                expectedInitialBatteryPct, minimumTurnaroundMinutes, arrivalStopoverType,
                flightType.getValue(), null, category.getValue(), vlosMode.getValue(), lostC2.getValue(),
                priority, specialOp);
    }

    private static Set<String> collectHubIds(Mission mission, List<Waypoint> waypoints) {
        Set<String> hubIds = new HashSet<>();
        if (mission.getDepartureHubId() != null) {
            hubIds.add(mission.getDepartureHubId());
        }
        if (mission.getArrivalHubId() != null) {
            hubIds.add(mission.getArrivalHubId());
        }
        for (Waypoint wp : waypoints) {
            if (wp.getHubId() != null && !wp.getHubId().isBlank()) {
                hubIds.add(wp.getHubId().trim());
            }
        }
        return hubIds;
    }
}
