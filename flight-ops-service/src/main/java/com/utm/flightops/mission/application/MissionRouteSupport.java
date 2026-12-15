package com.utm.flightops.mission.application;

import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.FlightType;
import com.utm.flightops.mission.domain.model.LostC2LinkProcedure;
import com.utm.flightops.mission.domain.model.OperationCategory;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.domain.model.VisualLineOfSightMode;
import com.utm.flightops.mission.domain.model.WaypointType;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.mapper.MissionMapper;
import com.utm.flightops.mission.infrastructure.mapper.WaypointMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

final class MissionRouteSupport {

    private static final double DEFAULT_CRUISE_SPEED_MPS = 15.0;

    private MissionRouteSupport() {
    }

    static <T> T runInTransaction(TransactionTemplate transactionTemplate, Supplier<T> work) {
        return transactionTemplate != null ? transactionTemplate.execute(status -> work.get()) : work.get();
    }

    static double calculateAnchoredDistance(
            MultiLegRouteSplitter routeSplitter,
            List<Waypoint> waypoints,
            HubBriefVm depHub,
            HubBriefVm arrHub) {
        return routeSplitter.calculateAnchoredDistance(
                MissionDomainMapper.toWaypointNodes(waypoints),
                MissionDomainMapper.toHubNode(depHub),
                MissionDomainMapper.toHubNode(arrHub));
    }

    static List<PlannedLegSpec> decomposeIntoLegs(
            MultiLegRouteSplitter routeSplitter,
            Mission mission,
            List<Waypoint> waypoints,
            Map<String, HubBriefVm> hubMap) {
        return routeSplitter.decomposeIntoLegs(
                        mission.getDepartureHubId(),
                        mission.getArrivalHubId(),
                        mission.getPayloadWeightKg(),
                        MissionDomainMapper.toWaypointNodes(waypoints),
                        MissionDomainMapper.toHubNodeMap(hubMap))
                .stream()
                .map(leg -> MissionDomainMapper.toPlannedLegSpec(mission, leg, waypoints))
                .toList();
    }

    static MissionVm toEnrichedMissionVm(
            Mission mission,
            HubBriefVm depHub,
            HubBriefVm arrHub,
            Double estimatedDistance,
            MissionMapper missionMapper,
            WaypointMapper waypointMapper,
            HubClientService hubClientService) {
        int wpCount = mission.getWaypoints() != null ? mission.getWaypoints().size() : 0;
        List<WaypointVm> waypoints = List.of();
        if (mission.getWaypoints() != null && !mission.getWaypoints().isEmpty()) {
            Set<String> wpHubIds = mission.getWaypoints().stream()
                    .map(Waypoint::getHubId)
                    .filter(id -> id != null && !id.isBlank())
                    .map(String::trim)
                    .collect(Collectors.toSet());
            if (wpHubIds.isEmpty()) {
                waypoints = waypointMapper.toVmList(mission.getWaypoints());
            } else {
                Map<String, HubBriefVm> wpHubs = new HashMap<>();
                if (depHub != null && depHub.id() != null) {
                    wpHubs.put(depHub.id().trim(), depHub);
                }
                if (arrHub != null && arrHub.id() != null) {
                    wpHubs.put(arrHub.id().trim(), arrHub);
                }
                Set<String> missingHubIds = wpHubIds.stream()
                        .filter(id -> !wpHubs.containsKey(id))
                        .collect(Collectors.toSet());
                if (!missingHubIds.isEmpty() && hubClientService != null) {
                    wpHubs.putAll(hubClientService.getHubsByIds(missingHubIds));
                }
                waypoints = mission.getWaypoints().stream()
                        .map(wp -> {
                            HubBriefVm h = wp.getHubId() != null ? wpHubs.get(wp.getHubId().trim()) : null;
                            return h != null ? waypointMapper.toVm(wp, null, h) : waypointMapper.toVm(wp);
                        })
                        .toList();
            }
        }
        return missionMapper.toVm(mission, wpCount, estimatedDistance, waypoints, depHub, arrHub);
    }

    static void initializeTerminalHubWaypoints(Mission mission, HubBriefVm depHub, HubBriefVm arrHub) {
        if (mission == null || depHub == null || arrHub == null
                || depHub.latitude() == null || depHub.longitude() == null
                || arrHub.latitude() == null || arrHub.longitude() == null) {
            return;
        }
        if (mission.getWaypoints() != null && !mission.getWaypoints().isEmpty()) {
            return;
        }
        mission.addWaypoint(buildTerminalHubWaypoint(mission, depHub, 1, true));
        mission.addWaypoint(buildTerminalHubWaypoint(mission, arrHub, 2, false));
    }

    static void syncTerminalHubWaypoints(
            Mission mission,
            String previousDepHubId,
            String previousArrHubId,
            HubBriefVm depHub,
            HubBriefVm arrHub) {
        if (mission == null) {
            return;
        }
        List<Waypoint> wps = mission.getWaypoints();
        if (wps == null || wps.isEmpty()) {
            initializeTerminalHubWaypoints(mission, depHub, arrHub);
            return;
        }
        Waypoint first = wps.getFirst();
        if (depHub != null && depHub.latitude() != null && depHub.longitude() != null
                && first.getWaypointType() == WaypointType.HUB
                && (first.getStopoverType() == null || first.getStopoverType() == StopoverType.NONE)
                && (first.getHubId() == null || first.getHubId().equals(previousDepHubId)
                        || first.getHubId().equals(mission.getDepartureHubId()))) {
            first.setHubId(depHub.id());
            first.setName("Departure: " + (depHub.name() != null ? depHub.name() : depHub.code()));
            first.setLatitude(depHub.latitude());
            first.setLongitude(depHub.longitude());
            first.setAltitude(0.0);
        }

        if (wps.size() >= 2) {
            Waypoint last = wps.getLast();
            if (arrHub != null && arrHub.latitude() != null && arrHub.longitude() != null
                    && last.getWaypointType() == WaypointType.HUB
                    && (last.getStopoverType() == null || last.getStopoverType() == StopoverType.NONE)
                    && (last.getHubId() == null || last.getHubId().equals(previousArrHubId)
                            || last.getHubId().equals(mission.getArrivalHubId()))) {
                last.setHubId(arrHub.id());
                last.setName("Arrival: " + (arrHub.name() != null ? arrHub.name() : arrHub.code()));
                last.setLatitude(arrHub.latitude());
                last.setLongitude(arrHub.longitude());
                last.setAltitude(0.0);
            }
        }
    }

    static Waypoint buildTerminalHubWaypoint(Mission mission, HubBriefVm hub, int sequence, boolean departure) {
        String labelPrefix = departure ? "Departure: " : "Arrival: ";
        String hubLabel = hub.name() != null && !hub.name().isBlank()
                ? hub.name()
                : (hub.code() != null ? hub.code() : hub.id());
        Map<String, Object> actions = new HashMap<>();
        actions.put("type", departure ? "takeoff" : "land");
        return Waypoint.builder()
                .mission(mission)
                .sequence(sequence)
                .name(labelPrefix + hubLabel)
                .waypointType(WaypointType.HUB)
                .hubId(hub.id())
                .latitude(hub.latitude())
                .longitude(hub.longitude())
                .altitude(0.0)
                .stopoverType(StopoverType.NONE)
                .groundTimeMinutes(0)
                .payloadDeltaKg(0.0)
                .hoverDurationSec(0)
                .waitForConfirmation(false)
                .actions(actions)
                .build();
    }

    static int calculateEstimatedDuration(List<Waypoint> waypoints, double distanceMeters) {
        double avgSpeed = DEFAULT_CRUISE_SPEED_MPS;
        int hoverTotalSec = 0;
        int groundTotalSec = 0;
        if (waypoints != null && !waypoints.isEmpty()) {
            double speedSum = 0.0;
            int speedCount = 0;
            for (Waypoint wp : waypoints) {
                if (wp.getSpeedToWaypoint() != null && wp.getSpeedToWaypoint() > 0) {
                    speedSum += wp.getSpeedToWaypoint();
                    speedCount++;
                }
                if (wp.getHoverDurationSec() != null && wp.getHoverDurationSec() > 0) {
                    hoverTotalSec += wp.getHoverDurationSec();
                }
                if (wp.getGroundTimeMinutes() != null && wp.getGroundTimeMinutes() > 0) {
                    groundTotalSec += wp.getGroundTimeMinutes() * 60;
                }
            }
            if (speedCount > 0) {
                avgSpeed = speedSum / speedCount;
            }
        }
        int cruiseSec = distanceMeters > 0 ? (int) Math.ceil(distanceMeters / Math.max(1.0, avgSpeed)) : 0;
        return cruiseSec + hoverTotalSec + groundTotalSec;
    }

    static void normalizeOperationProfile(Mission mission) {
        if (mission.getFlightType() == null) {
            mission.setFlightType(FlightType.DELIVERY);
        }
        if (mission.getOperationCategory() == null) {
            mission.setOperationCategory(OperationCategory.SPECIFIC);
        }
        if (mission.getVlosMode() == null) {
            mission.setVlosMode(VisualLineOfSightMode.BVLOS);
        }
        if (mission.getLostC2LinkProcedure() == null) {
            mission.setLostC2LinkProcedure(LostC2LinkProcedure.RETURN_TO_HOME);
        }
        boolean emergencyOrSpecial = mission.getFlightType() == FlightType.EMERGENCY
                || Boolean.TRUE.equals(mission.getSpecialOperation());
        if (emergencyOrSpecial) {
            mission.setSpecialOperation(Boolean.TRUE);
            int p = mission.getPriority() != null ? mission.getPriority() : 100;
            mission.setPriority(Math.max(100, p));
        } else {
            mission.setSpecialOperation(Boolean.FALSE);
            int p = mission.getPriority() != null ? mission.getPriority() : 0;
            mission.setPriority(Math.max(0, Math.min(100, p)));
        }
    }
}
