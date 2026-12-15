package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.MissionScheduleType;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.domain.model.WaypointType;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.mapper.MissionMapper;
import com.utm.flightops.mission.infrastructure.mapper.WaypointMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Optional;

@Service
public class MissionLifecycleUseCase {

    private final MissionRepository missionRepository;
    private final MissionMapper missionMapper;
    private final WaypointMapper waypointMapper;
    private final HubClientService hubClientService;
    private final MultiLegRouteSplitter routeSplitter;
    private final TransactionTemplate transactionTemplate;

    public MissionLifecycleUseCase(
            MissionRepository missionRepository,
            MissionMapper missionMapper,
            WaypointMapper waypointMapper,
            HubClientService hubClientService,
            MultiLegRouteSplitter routeSplitter,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.missionRepository = missionRepository;
        this.missionMapper = missionMapper;
        this.waypointMapper = waypointMapper;
        this.hubClientService = hubClientService;
        this.routeSplitter = routeSplitter;
        this.transactionTemplate = transactionTemplateProvider.getIfAvailable();
    }

    public MissionVm scheduleMission(String id) {
        Mission saved = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission mission = missionRepository.findByIdWithWaypoints(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", id));
            if (mission.getStatus() != MissionStatus.DRAFT && mission.getStatus() != MissionStatus.COMPLETED
                    && mission.getStatus() != MissionStatus.ABORTED && mission.getStatus() != MissionStatus.FAILED) {
                throw new BadRequestException(MessageCode.MISSION_NOT_IN_DRAFT_STATUS);
            }
            if ((mission.getScheduleType() != MissionScheduleType.SCHEDULED
                    && mission.getScheduleType() != MissionScheduleType.RECURRING)
                    || mission.getScheduledAt() == null || !mission.getScheduledAt().isAfter(ZonedDateTime.now())) {
                throw new BadRequestException(MessageCode.SCHEDULED_TIME_MUST_BE_FUTURE);
            }
            if (mission.getWaypoints() == null || mission.getWaypoints().size() < 2) {
                throw new BadRequestException(MessageCode.MISSION_WAYPOINTS_LESS_THAN_TWO,
                        "Mission must have at least 2 waypoints to be scheduled");
            }
            if (mission.getDepartureHubId() != null && mission.getDepartureHubId().equals(mission.getArrivalHubId())
                    && mission.getWaypoints().size() <= 2
                    && mission.getWaypoints().stream().allMatch(w -> w.getWaypointType() == WaypointType.HUB
                            && (w.getStopoverType() == null || w.getStopoverType() == StopoverType.NONE))) {
                throw new BadRequestException(MessageCode.MISSION_WAYPOINTS_LESS_THAN_TWO,
                        "Round-trip mission returning to the same hub requires at least 1 intermediate waypoint");
            }
            mission.setStatus(MissionStatus.SCHEDULED);
            return missionRepository.save(mission);
        });
        return enrichWithFetchedHubs(saved);
    }

    public MissionVm unscheduleMission(String id) {
        Mission saved = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission mission = missionRepository.findByIdWithWaypoints(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", id));
            if (mission.getStatus() != MissionStatus.SCHEDULED) {
                throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE,
                        "Only scheduled missions can be reverted to draft");
            }
            mission.setStatus(MissionStatus.DRAFT);
            return missionRepository.save(mission);
        });
        return enrichWithFetchedHubs(saved);
    }

    public MissionVm duplicateMission(String id) {
        String copiedId = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission original = missionRepository.findByIdWithWaypoints(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", id));
            Mission copy = missionMapper.cloneEntity(original);
            copy.setCode(BusinessCodeGenerator.generateUnique(
                    CodePatternRule.MISSION_CODE, missionRepository::existsByCode));
            copy.setName(original.getName() + " (Copy)");
            copy.setScheduleType(MissionScheduleType.IMMEDIATE);
            copy.setStatus(MissionStatus.DRAFT);
            Mission savedCopy = missionRepository.save(copy);

            if (original.getWaypoints() != null && !original.getWaypoints().isEmpty()) {
                for (Waypoint origWp : original.getWaypoints()) {
                    Waypoint wpCopy = waypointMapper.cloneEntity(origWp);
                    wpCopy.setMission(savedCopy);
                    if (origWp.getActions() != null) {
                        wpCopy.setActions(new HashMap<>(origWp.getActions()));
                    }
                    if (origWp.getConditions() != null) {
                        wpCopy.setConditions(new HashMap<>(origWp.getConditions()));
                    }
                    savedCopy.addWaypoint(wpCopy);
                }
                missionRepository.save(savedCopy);
            }
            return savedCopy.getId();
        });
        Mission copied = missionRepository.findByIdWithWaypoints(copiedId)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", copiedId));
        return enrichWithFetchedHubs(copied);
    }

    private MissionVm enrichWithFetchedHubs(Mission mission) {
        Optional<HubBriefVm> depHub = hubClientService.getHubById(mission.getDepartureHubId());
        Optional<HubBriefVm> arrHub = hubClientService.getHubById(mission.getArrivalHubId());
        double dist = MissionRouteSupport.calculateAnchoredDistance(
                routeSplitter, mission.getWaypoints(), depHub.orElse(null), arrHub.orElse(null));
        return MissionRouteSupport.toEnrichedMissionVm(
                mission, depHub.orElse(null), arrHub.orElse(null), dist,
                missionMapper, waypointMapper, hubClientService);
    }
}
