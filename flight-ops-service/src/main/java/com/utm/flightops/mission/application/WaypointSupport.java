package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.domain.model.WaypointType;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.mapper.WaypointMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class WaypointSupport {

    private WaypointSupport() {
    }

    static Mission findDraftMissionOrThrow(MissionRepository missionRepository, String missionId) {
        Mission mission = missionRepository.findById(missionId)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));
        if (mission.getStatus() != MissionStatus.DRAFT) {
            throw new BadRequestException(MessageCode.MISSION_NOT_IN_DRAFT_STATUS);
        }
        return mission;
    }

    static Waypoint findTerminalDepartureWaypoint(List<Waypoint> ordered, Mission mission) {
        if (ordered == null || ordered.size() < 2 || mission == null || mission.getDepartureHubId() == null) {
            return null;
        }
        Waypoint first = ordered.getFirst();
        return first.getWaypointType() == WaypointType.HUB
                && (first.getStopoverType() == null || first.getStopoverType() == StopoverType.NONE)
                && mission.getDepartureHubId().equals(first.getHubId()) ? first : null;
    }

    static Waypoint findTerminalArrivalWaypoint(List<Waypoint> ordered, Mission mission) {
        if (ordered == null || ordered.size() < 2 || mission == null || mission.getArrivalHubId() == null) {
            return null;
        }
        Waypoint last = ordered.getLast();
        return last.getWaypointType() == WaypointType.HUB
                && (last.getStopoverType() == null || last.getStopoverType() == StopoverType.NONE)
                && mission.getArrivalHubId().equals(last.getHubId()) ? last : null;
    }

    static boolean isTerminalEndpointWaypoint(Waypoint candidate, List<Waypoint> ordered, Mission mission) {
        if (candidate == null || candidate.getId() == null) {
            return false;
        }
        Waypoint dep = findTerminalDepartureWaypoint(ordered, mission);
        if (dep != null && candidate.getId().equals(dep.getId())) {
            return true;
        }
        Waypoint arr = findTerminalArrivalWaypoint(ordered, mission);
        return arr != null && candidate.getId().equals(arr.getId());
    }

    static List<WaypointVm> toEnrichedVmList(
            List<Waypoint> waypoints,
            Map<String, HubBriefVm> preloadedHubs,
            WaypointMapper waypointMapper,
            HubClientService hubClientService) {
        if (waypoints == null || waypoints.isEmpty()) {
            return List.of();
        }
        Set<String> hubIds = waypoints.stream()
                .map(Waypoint::getHubId)
                .filter(id -> id != null && !id.isBlank())
                .map(String::trim)
                .collect(Collectors.toSet());
        if (hubIds.isEmpty() || (preloadedHubs == null && hubClientService == null)) {
            return waypointMapper.toVmList(waypoints);
        }
        Map<String, HubBriefVm> hubMap = new HashMap<>();
        if (preloadedHubs != null) {
            hubMap.putAll(preloadedHubs);
        }
        Set<String> missing = hubIds.stream().filter(id -> !hubMap.containsKey(id)).collect(Collectors.toSet());
        if (!missing.isEmpty() && hubClientService != null) {
            hubMap.putAll(hubClientService.getHubsByIds(missing));
        }
        return waypoints.stream().map(wp -> {
            HubBriefVm hub = wp.getHubId() != null ? hubMap.get(wp.getHubId().trim()) : null;
            return hub != null ? waypointMapper.toVm(wp, null, hub) : waypointMapper.toVm(wp);
        }).toList();
    }

    static Map<String, HubBriefVm> fetchEndpointHubs(
            Mission mission, HubBriefVm alreadyFetched, HubClientService hubClientService) {
        Map<String, HubBriefVm> map = new HashMap<>();
        if (alreadyFetched != null && alreadyFetched.id() != null) {
            map.put(alreadyFetched.id(), alreadyFetched);
        }
        if (mission == null || hubClientService == null) {
            return map;
        }
        if (mission.getDepartureHubId() != null && !mission.getDepartureHubId().isBlank()
                && !map.containsKey(mission.getDepartureHubId())) {
            hubClientService.getHubById(mission.getDepartureHubId())
                    .ifPresent(h -> map.put(mission.getDepartureHubId(), h));
        }
        if (mission.getArrivalHubId() != null && !mission.getArrivalHubId().isBlank()
                && !map.containsKey(mission.getArrivalHubId())) {
            hubClientService.getHubById(mission.getArrivalHubId())
                    .ifPresent(h -> map.put(mission.getArrivalHubId(), h));
        }
        return map;
    }

    static void refreshMissionEstimates(
            MultiLegRouteSplitter routeSplitter,
            Mission mission,
            Waypoint newlySaved,
            Map<String, HubBriefVm> preloadedHubs) {
        if (mission == null || mission.getWaypoints() == null) {
            return;
        }
        List<Waypoint> current = new ArrayList<>(mission.getWaypoints());
        if (newlySaved != null && current.stream().noneMatch(
                w -> newlySaved == w || (newlySaved.getId() != null && newlySaved.getId().equals(w.getId())))) {
            current.add(newlySaved);
        }
        updateMissionEstimates(routeSplitter, mission, current, preloadedHubs);
    }

    static void updateMissionEstimates(
            MultiLegRouteSplitter routeSplitter,
            Mission mission,
            List<Waypoint> waypoints,
            Map<String, HubBriefVm> preloadedHubs) {
        if (mission == null) {
            return;
        }
        HubBriefVm depHub = preloadedHubs != null && mission.getDepartureHubId() != null
                ? preloadedHubs.get(mission.getDepartureHubId()) : null;
        HubBriefVm arrHub = preloadedHubs != null && mission.getArrivalHubId() != null
                ? preloadedHubs.get(mission.getArrivalHubId()) : null;
        double dist = MissionRouteSupport.calculateAnchoredDistance(routeSplitter, waypoints, depHub, arrHub);
        mission.setEstimatedDistance(dist);
        mission.setEstimatedDuration(MissionRouteSupport.calculateEstimatedDuration(waypoints, dist));
    }
}
