package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.AutoPlanHubsRequestVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.AutoPlanHubsResultVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointVm;
import com.utm.flightops.mission.domain.engine.HubStopoverPlanner;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.MissionRouteUnreachableException;
import com.utm.flightops.mission.domain.model.RoutePlanDomainResult;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class WaypointAutoPlanUseCase {

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final WaypointCrudUseCase waypointCrudUseCase;
    private final HubClientService hubClientService;
    private final DroneClientService droneClientService;
    private final HubStopoverPlanner hubStopoverPlanner;
    private final MultiLegRouteSplitter routeSplitter;
    private final TransactionTemplate transactionTemplate;

    public WaypointAutoPlanUseCase(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            WaypointCrudUseCase waypointCrudUseCase,
            ObjectProvider<HubClientService> hubClientServiceProvider,
            ObjectProvider<DroneClientService> droneClientServiceProvider,
            HubStopoverPlanner hubStopoverPlanner,
            MultiLegRouteSplitter routeSplitter,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.waypointCrudUseCase = waypointCrudUseCase;
        this.hubClientService = hubClientServiceProvider.getIfAvailable();
        this.droneClientService = droneClientServiceProvider.getIfAvailable();
        this.hubStopoverPlanner = hubStopoverPlanner;
        this.routeSplitter = routeSplitter;
        this.transactionTemplate = transactionTemplateProvider.getIfAvailable();
    }

    public AutoPlanHubsResultVm autoPlanHubs(String missionId, AutoPlanHubsRequestVm requestVm) {
        boolean persist = requestVm == null || requestVm.persist() == null || Boolean.TRUE.equals(requestVm.persist());
        Mission mission = persist
                ? waypointCrudUseCase.findDraftMissionOrThrow(missionId)
                : missionRepository.findById(missionId)
                        .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));

        List<Waypoint> existing = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
        boolean hasHubPair = mission.getDepartureHubId() != null && !mission.getDepartureHubId().isBlank()
                && mission.getArrivalHubId() != null && !mission.getArrivalHubId().isBlank();
        if (existing.size() < 2 && !hasHubPair) {
            throw new BadRequestException(MessageCode.MISSION_WAYPOINTS_LESS_THAN_TWO,
                    "Mission must have at least 2 waypoints or a departure/arrival hub pair to plan intermediate hubs");
        }

        DroneBriefVm referenceDrone = resolveReferenceDrone(mission, requestVm);
        Map<String, HubBriefVm> hubMap = collectMissionHubs(mission, existing);
        List<HubBriefVm> activeHubs = hubClientService != null ? hubClientService.getActiveHubs() : List.of();
        StopoverType preferredType = requestVm != null && requestVm.preferredStopoverType() != null
                ? requestVm.preferredStopoverType() : StopoverType.RECHARGE;

        RoutePlanDomainResult domainPlan;
        try {
            domainPlan = hubStopoverPlanner.planWaypointsWithHubs(
                    mission.getDepartureHubId(), mission.getArrivalHubId(), mission.getPayloadWeightKg(),
                    MissionDomainMapper.toWaypointNodes(existing),
                    MissionDomainMapper.toHubNodeMap(hubMap),
                    MissionDomainMapper.toHubNodes(activeHubs),
                    MissionDomainMapper.toDroneProfile(referenceDrone),
                    preferredType, 1.0);
        } catch (MissionRouteUnreachableException ex) {
            throw new BadRequestException(
                    MessageCode.MISSION_SEGMENT_EXCEEDS_HUB_NETWORK_RANGE, "segment", ex.getSegmentDetail());
        }

        Map<String, HubBriefVm> originals = new LinkedHashMap<>(hubMap);
        for (HubBriefVm h : activeHubs) {
            if (h != null && h.id() != null) {
                originals.putIfAbsent(h.id(), h);
            }
        }
        Map<String, HubBriefVm> enrichedHubMap = new LinkedHashMap<>();
        for (Map.Entry<String, MissionHubNode> e : domainPlan.enrichedHubMap().entrySet()) {
            enrichedHubMap.put(e.getKey(), MissionDomainMapper.toHubVm(e.getValue(), originals));
        }

        List<Waypoint> plannedEntities = domainPlan.plannedWaypoints().stream()
                .map(node -> MissionDomainMapper.toWaypointEntity(mission, node))
                .toList();

        List<Waypoint> finalWaypoints;
        double dist;
        int dur;
        if (persist && (domainPlan.insertedHubCount() > 0 || !domainPlan.notes().isEmpty())) {
            record PersistedPlan(List<Waypoint> waypoints, double dist, int dur) {}
            List<Waypoint> toSave = mergePlannedIntoManaged(mission, existing, plannedEntities);
            PersistedPlan persisted = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
                Mission managed = transactionTemplate != null
                        ? waypointCrudUseCase.findDraftMissionOrThrow(missionId) : mission;
                if (transactionTemplate != null) {
                    for (Waypoint w : toSave) {
                        w.setMission(managed);
                    }
                }
                waypointRepository.saveAll(toSave);
                waypointRepository.flush();
                List<Waypoint> reloaded = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
                double d = MissionRouteSupport.calculateAnchoredDistance(
                        routeSplitter, reloaded, enrichedHubMap.get(managed.getDepartureHubId()),
                        enrichedHubMap.get(managed.getArrivalHubId()));
                int duration = MissionRouteSupport.calculateEstimatedDuration(reloaded, d);
                managed.setEstimatedDistance(d);
                managed.setEstimatedDuration(duration);
                missionRepository.save(managed);
                return new PersistedPlan(reloaded, d, duration);
            });
            finalWaypoints = persisted.waypoints();
            dist = persisted.dist();
            dur = persisted.dur();
        } else {
            finalWaypoints = plannedEntities;
            dist = MissionRouteSupport.calculateAnchoredDistance(
                    routeSplitter, finalWaypoints, enrichedHubMap.get(mission.getDepartureHubId()),
                    enrichedHubMap.get(mission.getArrivalHubId()));
            dur = MissionRouteSupport.calculateEstimatedDuration(finalWaypoints, dist);
        }

        int legCount = MissionRouteSupport.decomposeIntoLegs(routeSplitter, mission, finalWaypoints, enrichedHubMap).size();
        List<WaypointVm> vmList = waypointCrudUseCase.toEnrichedVmList(finalWaypoints, enrichedHubMap);
        return new AutoPlanHubsResultVm(
                missionId, domainPlan.insertedHubCount(), finalWaypoints.size(), legCount,
                dist, dur, persist, vmList, domainPlan.notes());
    }

    private DroneBriefVm resolveReferenceDrone(Mission mission, AutoPlanHubsRequestVm requestVm) {
        String droneId = requestVm != null && requestVm.droneId() != null && !requestVm.droneId().isBlank()
                ? requestVm.droneId().trim()
                : (mission.getDroneId() != null && !mission.getDroneId().isBlank() ? mission.getDroneId().trim() : null);
        if (droneId != null && droneClientService != null) {
            return droneClientService.getDroneById(droneId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", droneId));
        }
        return null;
    }

    private Map<String, HubBriefVm> collectMissionHubs(Mission mission, List<Waypoint> waypoints) {
        if (hubClientService == null) {
            return new HashMap<>();
        }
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
        return new HashMap<>(hubClientService.getHubsByIds(hubIds));
    }

    private List<Waypoint> mergePlannedIntoManaged(
            Mission mission, List<Waypoint> existing, List<Waypoint> plannedWaypoints) {
        Map<String, Waypoint> managedById = existing.stream()
                .filter(w -> w.getId() != null)
                .collect(Collectors.toMap(Waypoint::getId, w -> w));
        List<Waypoint> toSave = new ArrayList<>(plannedWaypoints.size());
        int seq = 1;
        for (Waypoint planned : plannedWaypoints) {
            if (planned.getId() != null && managedById.containsKey(planned.getId())) {
                Waypoint managed = managedById.get(planned.getId());
                managed.setSequence(seq++);
                managed.setStopoverType(planned.getStopoverType());
                managed.setGroundTimeMinutes(planned.getGroundTimeMinutes());
                toSave.add(managed);
            } else {
                planned.setMission(mission);
                planned.setSequence(seq++);
                toSave.add(planned);
            }
        }
        return toSave;
    }
}
