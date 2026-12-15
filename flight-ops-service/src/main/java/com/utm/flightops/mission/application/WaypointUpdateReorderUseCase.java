package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointPutVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointReorderItemVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointReorderVm;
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

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class WaypointUpdateReorderUseCase {

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final WaypointMapper waypointMapper;
    private final AirspaceClientService airspaceClientService;
    private final HubClientService hubClientService;
    private final MultiLegRouteSplitter routeSplitter;
    private final TransactionTemplate transactionTemplate;

    public WaypointUpdateReorderUseCase(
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

    public WaypointVm updateWaypoint(String missionId, String waypointId, WaypointPutVm putVm) {
        record UpdateSnap(Mission mission, Waypoint waypoint, boolean isTerminal) {}
        UpdateSnap snap = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission m = WaypointSupport.findDraftMissionOrThrow(missionRepository, missionId);
            Waypoint wp = waypointRepository.findByIdAndMissionId(waypointId, missionId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.WAYPOINT_NOT_FOUND, "id", waypointId));
            List<Waypoint> ex = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
            return new UpdateSnap(m, wp, WaypointSupport.isTerminalEndpointWaypoint(wp, ex, m));
        });
        if (snap.isTerminal()) {
            return updateTerminalWaypoint(missionId, waypointId, snap.waypoint(), putVm);
        }

        Waypoint wpSnap = snap.waypoint();
        WaypointType currentType = wpSnap.getWaypointType() != null ? wpSnap.getWaypointType()
                : (wpSnap.getHubId() != null && !wpSnap.getHubId().isBlank() ? WaypointType.HUB : WaypointType.COORDINATE);
        String requestedHubId = putVm.hubId() != null && !putVm.hubId().isBlank() ? putVm.hubId().trim() : null;
        WaypointType targetType = putVm.waypointType() != null ? putVm.waypointType()
                : (requestedHubId != null ? WaypointType.HUB : currentType);
        String effectiveHubId = targetType == WaypointType.HUB
                ? (requestedHubId != null ? requestedHubId : wpSnap.getHubId()) : null;
        HubBriefVm stopoverHub = resolveStopoverHub(targetType, effectiveHubId);

        Double checkLat = putVm.latitude() != null ? putVm.latitude() : wpSnap.getLatitude();
        Double checkLon = putVm.longitude() != null ? putVm.longitude() : wpSnap.getLongitude();
        Double checkAlt = putVm.altitude() != null ? putVm.altitude() : wpSnap.getAltitude();
        if (targetType == WaypointType.COORDINATE && (checkAlt == null || checkAlt <= 0.0)) {
            throw new BadRequestException(MessageCode.INVALID_ALTITUDE);
        }
        Optional<String> safetyWarning = targetType == WaypointType.COORDINATE
                ? airspaceClientService.checkPointSafety(checkLat, checkLon, checkAlt) : Optional.empty();
        Map<String, HubBriefVm> endpointHubs = WaypointSupport.fetchEndpointHubs(
                snap.mission(), stopoverHub, hubClientService);
        final HubBriefVm fHub = stopoverHub;

        Waypoint saved = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission mission = transactionTemplate != null
                    ? WaypointSupport.findDraftMissionOrThrow(missionRepository, missionId) : snap.mission();
            Waypoint wp = transactionTemplate != null
                    ? waypointRepository.findByIdAndMissionId(waypointId, missionId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.WAYPOINT_NOT_FOUND, "id", waypointId))
                    : wpSnap;
            waypointMapper.updateEntityFromVm(putVm, wp);
            wp.setWaypointType(targetType);
            if (targetType == WaypointType.HUB) {
                wp.setHubId(fHub != null ? fHub.id() : effectiveHubId.trim());
                if (fHub != null && fHub.latitude() != null && fHub.longitude() != null) {
                    wp.setLatitude(fHub.latitude());
                    wp.setLongitude(fHub.longitude());
                }
                if (wp.getAltitude() == null || wp.getAltitude() < 0.0) {
                    wp.setAltitude(0.0);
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
                if (wp.getAltitude() == null || wp.getAltitude() <= 0.0) {
                    throw new BadRequestException(MessageCode.INVALID_ALTITUDE);
                }
            }
            Waypoint persisted = waypointRepository.save(wp);
            WaypointSupport.refreshMissionEstimates(routeSplitter, mission, null, endpointHubs);
            return persisted;
        });
        return fHub != null
                ? waypointMapper.toVm(saved, safetyWarning.orElse(null), fHub)
                : waypointMapper.toVm(saved, safetyWarning.orElse(null));
    }

    public List<WaypointVm> reorderWaypoints(String missionId, WaypointReorderVm reorderVm) {
        Mission mission = WaypointSupport.findDraftMissionOrThrow(missionRepository, missionId);
        List<Waypoint> existing = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
        Map<String, Waypoint> wpMap = existing.stream().collect(Collectors.toMap(Waypoint::getId, w -> w));

        Waypoint terminalDep = WaypointSupport.findTerminalDepartureWaypoint(existing, mission);
        Waypoint terminalArr = WaypointSupport.findTerminalArrivalWaypoint(existing, mission);
        boolean hasBothTerminals = terminalDep != null && terminalArr != null && existing.size() >= 2;
        int intermediateCount = hasBothTerminals ? existing.size() - 2 : existing.size();
        boolean isIntermediateOnly = hasBothTerminals && reorderVm.order().size() == intermediateCount
                && reorderVm.order().stream().noneMatch(i -> i.waypointId().equals(terminalDep.getId())
                        || i.waypointId().equals(terminalArr.getId()));

        if (!isIntermediateOnly && reorderVm.order().size() != existing.size()) {
            throw new BadRequestException(MessageCode.WAYPOINT_REORDER_INVALID);
        }
        int expectedSize = isIntermediateOnly ? intermediateCount : existing.size();
        Set<Integer> assigned = new HashSet<>();
        for (WaypointReorderItemVm item : reorderVm.order()) {
            if (!wpMap.containsKey(item.waypointId()) || item.sequence() == null
                    || item.sequence() < 1 || item.sequence() > expectedSize || !assigned.add(item.sequence())) {
                throw new BadRequestException(MessageCode.WAYPOINT_REORDER_INVALID);
            }
        }
        applyReorder(reorderVm, wpMap, existing.size(), terminalDep, terminalArr, isIntermediateOnly, intermediateCount);

        Map<String, HubBriefVm> endpointHubs = WaypointSupport.fetchEndpointHubs(mission, null, hubClientService);
        List<Waypoint> sorted = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission managed = transactionTemplate != null
                    ? WaypointSupport.findDraftMissionOrThrow(missionRepository, missionId) : mission;
            waypointRepository.saveAll(existing);
            List<Waypoint> reloaded = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
            WaypointSupport.updateMissionEstimates(routeSplitter, managed, reloaded, endpointHubs);
            return reloaded;
        });
        return WaypointSupport.toEnrichedVmList(sorted, endpointHubs, waypointMapper, hubClientService);
    }

    private WaypointVm updateTerminalWaypoint(String missionId, String waypointId, Waypoint termWp, WaypointPutVm putVm) {
        if (putVm.waypointType() == WaypointType.COORDINATE
                || (putVm.hubId() != null && !putVm.hubId().isBlank() && !putVm.hubId().trim().equals(termWp.getHubId()))) {
            throw new BadRequestException(MessageCode.WAYPOINT_HUB_REQUIRED,
                    "Cannot convert or change hubId of terminal Departure/Arrival waypoint; update mission Departure/Arrival Hub instead");
        }
        Waypoint saved = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Waypoint managed = transactionTemplate != null
                    ? waypointRepository.findByIdAndMissionId(waypointId, missionId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.WAYPOINT_NOT_FOUND, "id", waypointId))
                    : termWp;
            if (putVm.name() != null && !putVm.name().isBlank()) {
                managed.setName(putVm.name().trim());
            }
            if (putVm.conditions() != null) {
                managed.setConditions(putVm.conditions());
            }
            return waypointRepository.save(managed);
        });
        HubBriefVm termHub = hubClientService != null && saved.getHubId() != null
                ? hubClientService.getHubById(saved.getHubId()).orElse(null) : null;
        return termHub != null ? waypointMapper.toVm(saved, null, termHub) : waypointMapper.toVm(saved, null);
    }

    private HubBriefVm resolveStopoverHub(WaypointType targetType, String effectiveHubId) {
        if (targetType != WaypointType.HUB) {
            return null;
        }
        if (effectiveHubId == null || effectiveHubId.isBlank()) {
            throw new BadRequestException(MessageCode.WAYPOINT_HUB_REQUIRED);
        }
        if (hubClientService == null) {
            return null;
        }
        HubBriefVm hub = hubClientService.getHubById(effectiveHubId.trim())
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", effectiveHubId));
        if (!hub.isActive()) {
            throw new BadRequestException(MessageCode.HUB_NOT_ACTIVE, "id", effectiveHubId);
        }
        return hub;
    }

    private void applyReorder(
            WaypointReorderVm reorderVm, Map<String, Waypoint> wpMap, int totalSize,
            Waypoint terminalDep, Waypoint terminalArr, boolean isIntermediateOnly, int intermediateCount) {
        if (isIntermediateOnly) {
            terminalDep.setSequence(1);
            for (WaypointReorderItemVm item : reorderVm.order()) {
                wpMap.get(item.waypointId()).setSequence(item.sequence() + 1);
            }
            terminalArr.setSequence(intermediateCount + 2);
            return;
        }
        if (terminalDep != null && reorderVm.order().stream()
                .anyMatch(i -> i.waypointId().equals(terminalDep.getId()) && i.sequence() != 1)) {
            throw new BadRequestException(MessageCode.WAYPOINT_REORDER_INVALID,
                    "Terminal Departure Hub waypoint must remain at sequence 1");
        }
        if (terminalArr != null && reorderVm.order().stream()
                .anyMatch(i -> i.waypointId().equals(terminalArr.getId()) && i.sequence() != totalSize)) {
            throw new BadRequestException(MessageCode.WAYPOINT_REORDER_INVALID,
                    "Terminal Arrival Hub waypoint must remain at final sequence");
        }
        for (WaypointReorderItemVm item : reorderVm.order()) {
            wpMap.get(item.waypointId()).setSequence(item.sequence());
        }
    }
}
