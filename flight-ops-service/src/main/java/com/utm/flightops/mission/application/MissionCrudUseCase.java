package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionListVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPostVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPutVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.MissionScheduleType;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.mapper.MissionMapper;
import com.utm.flightops.mission.infrastructure.mapper.WaypointMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
public class MissionCrudUseCase {

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final MissionMapper missionMapper;
    private final WaypointMapper waypointMapper;
    private final HubClientService hubClientService;
    private final MultiLegRouteSplitter routeSplitter;
    private final TransactionTemplate transactionTemplate;

    public MissionCrudUseCase(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            MissionMapper missionMapper,
            WaypointMapper waypointMapper,
            HubClientService hubClientService,
            MultiLegRouteSplitter routeSplitter,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.missionMapper = missionMapper;
        this.waypointMapper = waypointMapper;
        this.hubClientService = hubClientService;
        this.routeSplitter = routeSplitter;
        this.transactionTemplate = transactionTemplateProvider.getIfAvailable();
    }

    public MissionVm createMission(MissionPostVm postVm) {
        HubBriefVm depHub = hubClientService.getHubById(postVm.departureHubId())
                .orElseThrow(() -> new NotFoundException(
                        MessageCode.DEPARTURE_HUB_NOT_FOUND, "id", postVm.departureHubId()));
        HubBriefVm arrHub = hubClientService.getHubById(postVm.arrivalHubId())
                .orElseThrow(() -> new NotFoundException(
                        MessageCode.ARRIVAL_HUB_NOT_FOUND, "id", postVm.arrivalHubId()));

        if (postVm.scheduleType() == MissionScheduleType.SCHEDULED
                && (postVm.scheduledAt() == null || !postVm.scheduledAt().isAfter(ZonedDateTime.now()))) {
            throw new BadRequestException(MessageCode.SCHEDULED_TIME_MUST_BE_FUTURE);
        }

        String code = resolveMissionCode(postVm.code());
        Mission saved = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission mission = missionMapper.toEntity(postVm);
            mission.setCode(code);
            mission.setStatus(MissionStatus.DRAFT);
            MissionRouteSupport.normalizeOperationProfile(mission);
            MissionRouteSupport.initializeTerminalHubWaypoints(mission, depHub, arrHub);
            double dist = MissionRouteSupport.calculateAnchoredDistance(routeSplitter, mission.getWaypoints(), depHub, arrHub);
            mission.setEstimatedDistance(dist);
            mission.setEstimatedDuration(MissionRouteSupport.calculateEstimatedDuration(mission.getWaypoints(), dist));
            return missionRepository.save(mission);
        });

        double dist = saved.getEstimatedDistance() != null
                ? saved.getEstimatedDistance()
                : MissionRouteSupport.calculateAnchoredDistance(routeSplitter, saved.getWaypoints(), depHub, arrHub);
        return MissionRouteSupport.toEnrichedMissionVm(
                saved, depHub, arrHub, dist, missionMapper, waypointMapper, hubClientService);
    }

    public MissionListVm getMissions(
            String status, String departureHubId, String arrivalHubId, String droneId,
            String scheduleType, Integer limit, Integer offset) {
        Specification<Mission> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null && !status.isBlank()) {
                try {
                    predicates.add(cb.equal(root.get("status"), MissionStatus.fromValue(status.trim())));
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (departureHubId != null && !departureHubId.isBlank()) {
                predicates.add(cb.equal(root.get("departureHubId"), departureHubId.trim()));
            }
            if (arrivalHubId != null && !arrivalHubId.isBlank()) {
                predicates.add(cb.equal(root.get("arrivalHubId"), arrivalHubId.trim()));
            }
            if (droneId != null && !droneId.isBlank()) {
                predicates.add(cb.equal(root.get("droneId"), droneId.trim()));
            }
            if (scheduleType != null && !scheduleType.isBlank()) {
                try {
                    predicates.add(cb.equal(root.get("scheduleType"), MissionScheduleType.fromValue(scheduleType.trim())));
                } catch (IllegalArgumentException ignored) {
                }
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        int pageSize = (limit != null && limit > 0) ? limit : 20;
        int pageOffset = offset != null ? Math.max(0, offset) : 0;
        Pageable pageable = PageRequest.of(pageOffset / pageSize, pageSize, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<Mission> page = missionRepository.findAll(spec, pageable);

        Set<String> hubIds = new HashSet<>();
        List<String> missionIds = new ArrayList<>();
        for (Mission m : page.getContent()) {
            missionIds.add(m.getId());
            if (m.getDepartureHubId() != null) {
                hubIds.add(m.getDepartureHubId());
            }
            if (m.getArrivalHubId() != null) {
                hubIds.add(m.getArrivalHubId());
            }
        }
        Map<String, HubBriefVm> hubMap = hubClientService.getHubsByIds(hubIds);
        Map<String, Long> wpCountMap = new HashMap<>();
        if (!missionIds.isEmpty()) {
            for (Object[] row : waypointRepository.countByMissionIds(missionIds)) {
                wpCountMap.put((String) row[0], ((Number) row[1]).longValue());
            }
        }

        List<MissionVm> items = page.getContent().stream()
                .map(m -> missionMapper.toVm(m, wpCountMap.getOrDefault(m.getId(), 0L).intValue(),
                        m.getEstimatedDistance(), null, hubMap.get(m.getDepartureHubId()),
                        hubMap.get(m.getArrivalHubId())))
                .toList();
        return MissionListVm.of(items, page.getTotalElements());
    }

    public MissionVm getMissionById(String id) {
        Mission mission = missionRepository.findByIdWithWaypoints(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", id));
        return enrichWithFetchedHubs(mission);
    }

    public MissionVm updateMission(String id, MissionPutVm putVm) {
        Mission mission = missionRepository.findByIdWithWaypoints(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", id));
        if (mission.getStatus() == MissionStatus.EXECUTING) {
            throw new BadRequestException(MessageCode.CANNOT_EDIT_EXECUTING_MISSION);
        }
        if (mission.getStatus() != MissionStatus.DRAFT) {
            throw new BadRequestException(MessageCode.MISSION_NOT_IN_DRAFT_STATUS);
        }

        MissionScheduleType targetType = putVm.scheduleType() != null ? putVm.scheduleType() : mission.getScheduleType();
        ZonedDateTime targetAt = putVm.scheduledAt() != null ? putVm.scheduledAt() : mission.getScheduledAt();
        if (targetType == MissionScheduleType.SCHEDULED
                && (targetAt == null || !targetAt.isAfter(ZonedDateTime.now()))) {
            throw new BadRequestException(MessageCode.SCHEDULED_TIME_MUST_BE_FUTURE);
        }

        HubBriefVm validatedDepHub = validateHubChange(
                putVm.departureHubId(), mission.getDepartureHubId(), MessageCode.DEPARTURE_HUB_NOT_FOUND);
        HubBriefVm validatedArrHub = validateHubChange(
                putVm.arrivalHubId(), mission.getArrivalHubId(), MessageCode.ARRIVAL_HUB_NOT_FOUND);
        HubBriefVm depHub = validatedDepHub != null ? validatedDepHub : fetchExistingHub(mission.getDepartureHubId());
        HubBriefVm arrHub = validatedArrHub != null ? validatedArrHub : fetchExistingHub(mission.getArrivalHubId());

        Mission updated = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission managed = transactionTemplate != null
                    ? missionRepository.findByIdWithWaypoints(id)
                            .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", id))
                    : mission;
            String prevDep = managed.getDepartureHubId();
            String prevArr = managed.getArrivalHubId();
            missionMapper.updateEntityFromVm(putVm, managed);
            MissionRouteSupport.normalizeOperationProfile(managed);
            MissionRouteSupport.syncTerminalHubWaypoints(managed, prevDep, prevArr, depHub, arrHub);
            double dist = MissionRouteSupport.calculateAnchoredDistance(routeSplitter, managed.getWaypoints(), depHub, arrHub);
            managed.setEstimatedDistance(dist);
            managed.setEstimatedDuration(MissionRouteSupport.calculateEstimatedDuration(managed.getWaypoints(), dist));
            return missionRepository.save(managed);
        });

        double dist = updated.getEstimatedDistance() != null
                ? updated.getEstimatedDistance()
                : MissionRouteSupport.calculateAnchoredDistance(routeSplitter, updated.getWaypoints(), depHub, arrHub);
        return MissionRouteSupport.toEnrichedMissionVm(
                updated, depHub, arrHub, dist, missionMapper, waypointMapper, hubClientService);
    }

    @Transactional
    public void deleteMission(String id) {
        Mission mission = missionRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", id));
        if (mission.getStatus() == MissionStatus.EXECUTING || mission.getStatus() == MissionStatus.PAUSED) {
            throw new BadRequestException(MessageCode.CANNOT_DELETE_EXECUTING_MISSION);
        }
        missionRepository.delete(mission);
    }

    private String resolveMissionCode(String rawCode) {
        if (rawCode == null || rawCode.trim().isBlank()) {
            return BusinessCodeGenerator.generateUnique(CodePatternRule.MISSION_CODE, missionRepository::existsByCode);
        }
        String code = rawCode.trim().toUpperCase();
        if (missionRepository.existsByCode(code)) {
            throw new DuplicatedException(MessageCode.MISSION_CODE_ALREADY_EXISTED, "code", code);
        }
        return code;
    }

    private HubBriefVm validateHubChange(String requestedId, String currentId, String notFoundCode) {
        if (requestedId == null || requestedId.isBlank()) {
            return null;
        }
        String targetId = requestedId.trim();
        if (targetId.equals(currentId)) {
            return null;
        }
        return hubClientService.getHubById(targetId)
                .orElseThrow(() -> new NotFoundException(notFoundCode, "id", requestedId));
    }

    private HubBriefVm fetchExistingHub(String currentId) {
        return currentId != null ? hubClientService.getHubById(currentId).orElse(null) : null;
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
