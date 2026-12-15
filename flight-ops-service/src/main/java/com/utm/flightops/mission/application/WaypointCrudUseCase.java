package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointPostVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.domain.model.WaypointType;
import com.utm.flightops.mission.infrastructure.client.AirspaceClientService;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.mapper.WaypointMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class WaypointCrudUseCase {

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final WaypointMapper waypointMapper;
    private final AirspaceClientService airspaceClientService;
    private final HubClientService hubClientService;
    private final MultiLegRouteSplitter routeSplitter;
    private final TransactionTemplate transactionTemplate;

    public WaypointCrudUseCase(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            WaypointMapper waypointMapper,
            AirspaceClientService airspaceClientService,
            ObjectProvider<HubClientService> hubClientServiceProvider,
            MultiLegRouteSplitter routeSplitter,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.waypointMapper = waypointMapper;
        this.airspaceClientService = airspaceClientService;
        this.hubClientService = hubClientServiceProvider.getIfAvailable();
        this.routeSplitter = routeSplitter;
        this.transactionTemplate = transactionTemplateProvider.getIfAvailable();
    }

    public WaypointVm addWaypoint(String missionId, WaypointPostVm postVm) {
        record ReadSnap(Mission mission, List<Waypoint> existing, Waypoint terminalArrival, int nextSeq) {}
        ReadSnap snap = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission m = WaypointSupport.findDraftMissionOrThrow(missionRepository, missionId);
            List<Waypoint> ex = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
            Waypoint term = WaypointSupport.findTerminalArrivalWaypoint(ex, m);
            return new ReadSnap(m, ex, term, nextSequence(missionId, ex, term));
        });
        String rawHubId = postVm.hubId() != null && !postVm.hubId().isBlank() ? postVm.hubId().trim() : null;
        WaypointType resolvedType = postVm.waypointType() != null ? postVm.waypointType()
                : (rawHubId != null ? WaypointType.HUB : WaypointType.COORDINATE);
        Double lat = postVm.latitude();
        Double lon = postVm.longitude();
        Double altitude = postVm.altitude();
        HubBriefVm stopoverHub = null;
        if (resolvedType == WaypointType.HUB) {
            if (rawHubId == null) {
                throw new BadRequestException(MessageCode.WAYPOINT_HUB_REQUIRED);
            }
            if (hubClientService != null) {
                stopoverHub = hubClientService.getHubById(rawHubId)
                        .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", rawHubId));
                if (!stopoverHub.isActive()) {
                    throw new BadRequestException(MessageCode.HUB_NOT_ACTIVE, "id", rawHubId);
                }
                if (stopoverHub.latitude() != null && stopoverHub.longitude() != null) {
                    lat = stopoverHub.latitude();
                    lon = stopoverHub.longitude();
                }
            }
            if (altitude == null) {
                altitude = 0.0;
            }
            if (altitude < 0.0) {
                throw new BadRequestException(MessageCode.INVALID_ALTITUDE);
            }
        } else if (altitude == null || altitude <= 0.0) {
            throw new BadRequestException(MessageCode.INVALID_ALTITUDE);
        }
        if (lat == null || lon == null) {
            throw new BadRequestException(MessageCode.INVALID_COORDINATES);
        }

        Optional<String> safetyWarning = resolvedType == WaypointType.COORDINATE
                ? airspaceClientService.checkPointSafety(lat, lon, altitude) : Optional.empty();
        Map<String, HubBriefVm> endpointHubs = WaypointSupport.fetchEndpointHubs(
                snap.mission(), stopoverHub, hubClientService);
        final Double fLat = lat;
        final Double fLon = lon;
        final Double fAlt = altitude;
        final HubBriefVm fHub = stopoverHub;

        Waypoint saved = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission mission = transactionTemplate != null
                    ? WaypointSupport.findDraftMissionOrThrow(missionRepository, missionId) : snap.mission();
            List<Waypoint> existing = transactionTemplate != null
                    ? waypointRepository.findByMissionIdOrderBySequenceAsc(missionId) : snap.existing();
            Waypoint terminalArrival = transactionTemplate != null
                    ? WaypointSupport.findTerminalArrivalWaypoint(existing, mission) : snap.terminalArrival();
            int nextSeq = transactionTemplate != null
                    ? nextSequence(missionId, existing, terminalArrival) : snap.nextSeq();
            Waypoint wp = waypointMapper.toEntity(postVm);
            wp.setMission(mission);
            wp.setSequence(nextSeq);
            wp.setWaypointType(resolvedType);
            wp.setLatitude(fLat);
            wp.setLongitude(fLon);
            wp.setAltitude(fAlt);
            if (wp.getWaitForConfirmation() == null) {
                wp.setWaitForConfirmation(false);
            }
            applyHubOrCoordinateDefaults(wp, resolvedType, fHub, rawHubId);
            if (terminalArrival != null) {
                terminalArrival.setSequence(nextSeq + 1);
                waypointRepository.save(terminalArrival);
            }
            Waypoint persisted = waypointRepository.save(wp);
            WaypointSupport.refreshMissionEstimates(routeSplitter, mission, persisted, endpointHubs);
            return persisted;
        });
        return fHub != null
                ? waypointMapper.toVm(saved, safetyWarning.orElse(null), fHub)
                : waypointMapper.toVm(saved, safetyWarning.orElse(null));
    }

    public List<WaypointVm> getWaypoints(String missionId) {
        List<Waypoint> waypoints = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            if (!missionRepository.existsById(missionId)) {
                throw new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId);
            }
            return waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
        });
        return WaypointSupport.toEnrichedVmList(waypoints, null, waypointMapper, hubClientService);
    }

    public void deleteWaypoint(String missionId, String waypointId) {
        record DelSnap(Mission mission, Waypoint waypoint) {}
        DelSnap snap = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission m = WaypointSupport.findDraftMissionOrThrow(missionRepository, missionId);
            Waypoint wp = waypointRepository.findByIdAndMissionId(waypointId, missionId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.WAYPOINT_NOT_FOUND, "id", waypointId));
            List<Waypoint> existing = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
            if (WaypointSupport.isTerminalEndpointWaypoint(wp, existing, m)) {
                throw new BadRequestException(MessageCode.WAYPOINT_REORDER_INVALID,
                        "Cannot delete terminal Departure or Arrival Hub waypoint; update mission Departure/Arrival Hub instead");
            }
            return new DelSnap(m, wp);
        });
        Map<String, HubBriefVm> endpointHubs = WaypointSupport.fetchEndpointHubs(
                snap.mission(), null, hubClientService);
        MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission mission = transactionTemplate != null
                    ? WaypointSupport.findDraftMissionOrThrow(missionRepository, missionId) : snap.mission();
            Waypoint wp = transactionTemplate != null
                    ? waypointRepository.findByIdAndMissionId(waypointId, missionId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.WAYPOINT_NOT_FOUND, "id", waypointId))
                    : snap.waypoint();
            waypointRepository.delete(wp);
            waypointRepository.flush();
            List<Waypoint> remaining = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
            int seq = 1;
            for (Waypoint w : remaining) {
                w.setSequence(seq++);
            }
            waypointRepository.saveAll(remaining);
            WaypointSupport.updateMissionEstimates(routeSplitter, mission, remaining, endpointHubs);
            return null;
        });
    }

    List<WaypointVm> toEnrichedVmList(List<Waypoint> waypoints, Map<String, HubBriefVm> preloadedHubs) {
        return WaypointSupport.toEnrichedVmList(waypoints, preloadedHubs, waypointMapper, hubClientService);
    }

    Mission findDraftMissionOrThrow(String missionId) {
        return WaypointSupport.findDraftMissionOrThrow(missionRepository, missionId);
    }

    private void applyHubOrCoordinateDefaults(Waypoint wp, WaypointType type, HubBriefVm hub, String rawHubId) {
        if (type == WaypointType.HUB) {
            wp.setHubId(hub != null ? hub.id() : rawHubId);
            if (wp.getName() == null || wp.getName().isBlank()) {
                wp.setName("Hub Stopover: " + (hub != null ? hub.name() : rawHubId));
            }
            if (wp.getStopoverType() == null || wp.getStopoverType() == StopoverType.NONE) {
                wp.setStopoverType(StopoverType.RECHARGE);
            }
            if (wp.getGroundTimeMinutes() == null) {
                wp.setGroundTimeMinutes(wp.getStopoverType().getDefaultGroundTimeMinutes());
            }
        } else {
            wp.setHubId(null);
            wp.setStopoverType(StopoverType.NONE);
            wp.setGroundTimeMinutes(null);
        }
    }

    private int nextSequence(String missionId, List<Waypoint> existing, Waypoint terminalArrival) {
        if (terminalArrival != null) {
            return terminalArrival.getSequence();
        }
        if (existing != null && !existing.isEmpty()) {
            return existing.getLast().getSequence() + 1;
        }
        return waypointRepository.findMaxSequenceByMissionId(missionId) + 1;
    }
}
