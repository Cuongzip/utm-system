package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionBlueprintVm;
import com.utm.flightops.mission.api.viewmodel.template.MissionTemplateInstantiatePostVm;
import com.utm.flightops.mission.api.viewmodel.template.TemplateVariableVm;
import com.utm.flightops.mission.api.viewmodel.template.WaypointBlueprintVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.engine.TemplateVariableInterpolator;
import com.utm.flightops.mission.domain.model.MissionScheduleType;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.domain.model.WaypointType;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionTemplate;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionTemplateRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class MissionTemplateInstantiationUseCase {

    private final MissionTemplateUseCase templateUseCase;
    private final MissionTemplateRepository templateRepository;
    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final MissionService missionService;
    private final HubClientService hubClientService;
    private final MultiLegRouteSplitter routeSplitter;
    private final TemplateVariableInterpolator interpolator;
    private final TransactionTemplate transactionTemplate;

    public MissionTemplateInstantiationUseCase(
            MissionTemplateUseCase templateUseCase,
            MissionTemplateRepository templateRepository,
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            MissionService missionService,
            HubClientService hubClientService,
            MultiLegRouteSplitter routeSplitter,
            TemplateVariableInterpolator interpolator,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.templateUseCase = templateUseCase;
        this.templateRepository = templateRepository;
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.missionService = missionService;
        this.hubClientService = hubClientService;
        this.routeSplitter = routeSplitter;
        this.interpolator = interpolator;
        this.transactionTemplate = transactionTemplateProvider.getIfAvailable();
    }

    public MissionVm instantiateTemplate(String id, MissionTemplateInstantiatePostVm postVm) {
        MissionTemplate template = templateUseCase.findLatestTemplateOrThrow(id);
        Map<String, Object> values = collectAndValidateVariables(template, postVm);

        MissionBlueprintVm blueprint = template.getBlueprint();
        List<Waypoint> resolvedWaypoints = resolveWaypoints(blueprint, values);

        String departureHubId = resolveHubId(
                postVm != null ? postVm.departureHubId() : null,
                values.get("departure_hub"),
                resolvedWaypoints.isEmpty() ? null : resolvedWaypoints.getFirst());
        if (departureHubId == null) {
            throw new BadRequestException(MessageCode.DEPARTURE_HUB_NOT_FOUND,
                    "Could not determine departure hub for template instantiation");
        }
        String arrivalHubId = resolveHubId(
                postVm != null ? postVm.arrivalHubId() : null,
                values.get("arrival_hub"),
                resolvedWaypoints.isEmpty() ? null : resolvedWaypoints.getLast());
        final String resolvedArrivalHubId = arrivalHubId != null ? arrivalHubId : departureHubId;

        HubBriefVm depHub = hubClientService.getHubById(departureHubId)
                .orElseThrow(() -> new NotFoundException(MessageCode.DEPARTURE_HUB_NOT_FOUND, "id", departureHubId));
        HubBriefVm arrHub = hubClientService.getHubById(resolvedArrivalHubId)
                .orElseThrow(() -> new NotFoundException(MessageCode.ARRIVAL_HUB_NOT_FOUND, "id", resolvedArrivalHubId));

        Mission mission = buildDraftMission(template, blueprint, postVm, values,
                departureHubId, resolvedArrivalHubId, resolvedWaypoints, depHub, arrHub);

        Mission savedMission = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission persisted = missionRepository.save(mission);
            waypointRepository.saveAll(assembleFinalWaypoints(
                    persisted, resolvedWaypoints, departureHubId, resolvedArrivalHubId, depHub, arrHub));
            template.setUsageCount((template.getUsageCount() != null ? template.getUsageCount() : 0) + 1);
            templateRepository.save(template);
            return persisted;
        });

        return missionService.getMissionById(savedMission.getId());
    }

    private Map<String, Object> collectAndValidateVariables(
            MissionTemplate template, MissionTemplateInstantiatePostVm postVm) {
        Map<String, Object> values = new HashMap<>();
        if (template.getVariables() != null) {
            for (TemplateVariableVm variable : template.getVariables()) {
                if (variable.defaultValue() != null) {
                    values.put(variable.key(), variable.defaultValue());
                }
            }
        }
        if (postVm != null && postVm.variableValues() != null) {
            values.putAll(postVm.variableValues());
        }
        if (template.getVariables() != null) {
            for (TemplateVariableVm variable : template.getVariables()) {
                Object val = values.get(variable.key());
                if (variable.required() && (val == null || (val instanceof String s && s.isBlank()))) {
                    throw new BadRequestException(MessageCode.TEMPLATE_VARIABLE_MISSING,
                            "Required template variable missing: " + variable.key());
                }
            }
        }
        return values;
    }

    private Mission buildDraftMission(
            MissionTemplate template, MissionBlueprintVm blueprint, MissionTemplateInstantiatePostVm postVm,
            Map<String, Object> values, String departureHubId, String arrivalHubId,
            List<Waypoint> resolvedWaypoints, HubBriefVm depHub, HubBriefVm arrHub) {
        String missionName = (postVm != null && postVm.missionName() != null && !postVm.missionName().isBlank())
                ? interpolator.interpolateText(postVm.missionName().trim(), values)
                : interpolator.interpolateText(template.getName(), values) + " - " + LocalDate.now();
        MissionScheduleType scheduleType = (postVm != null && postVm.scheduleType() != null) ? postVm.scheduleType()
                : (blueprint != null && blueprint.defaultScheduleType() != null
                        ? blueprint.defaultScheduleType() : MissionScheduleType.IMMEDIATE);
        double dist = MissionRouteSupport.calculateAnchoredDistance(routeSplitter, resolvedWaypoints, depHub, arrHub);
        if (dist <= 0 && blueprint != null && blueprint.estimatedDistance() != null) {
            dist = blueprint.estimatedDistance();
        }
        int dur = MissionRouteSupport.calculateEstimatedDuration(resolvedWaypoints, dist);
        if (dur <= 0 && blueprint != null && blueprint.estimatedDuration() != null) {
            dur = blueprint.estimatedDuration();
        }
        return Mission.builder()
                .code(BusinessCodeGenerator.generateUnique(CodePatternRule.MISSION_CODE, missionRepository::existsByCode))
                .name(missionName)
                .description(interpolator.interpolateText(template.getDescription(), values))
                .payloadWeightKg(blueprint != null && blueprint.payloadWeightKg() != null ? blueprint.payloadWeightKg() : 0.0)
                .departureHubId(departureHubId)
                .arrivalHubId(arrivalHubId)
                .droneId(postVm != null && postVm.droneId() != null && !postVm.droneId().isBlank()
                        ? postVm.droneId().trim() : interpolator.asString(values.get("drone_id")))
                .pilotId(postVm != null && postVm.pilotId() != null && !postVm.pilotId().isBlank()
                        ? postVm.pilotId().trim() : null)
                .scheduleType(scheduleType)
                .scheduledAt(postVm != null ? postVm.scheduledAt() : null)
                .triggerConditions(blueprint != null ? blueprint.defaultTriggerConditions() : null)
                .requiredCapabilities(blueprint != null ? blueprint.requiredCapabilities() : null)
                .templateId(template.getId())
                .templateVersion(template.getVersion())
                .status(MissionStatus.DRAFT)
                .estimatedDistance(dist)
                .estimatedDuration(dur)
                .build();
    }

    private List<Waypoint> assembleFinalWaypoints(
            Mission savedMission, List<Waypoint> resolvedWaypoints,
            String departureHubId, String arrivalHubId, HubBriefVm depHub, HubBriefVm arrHub) {
        List<Waypoint> finalWaypoints = new ArrayList<>();
        boolean hasDepTerminal = !resolvedWaypoints.isEmpty()
                && resolvedWaypoints.getFirst().getWaypointType() == WaypointType.HUB
                && departureHubId.equals(resolvedWaypoints.getFirst().getHubId())
                && (resolvedWaypoints.getFirst().getStopoverType() == null
                        || resolvedWaypoints.getFirst().getStopoverType() == StopoverType.NONE);
        boolean hasArrTerminal = resolvedWaypoints.size() >= 2
                && resolvedWaypoints.getLast().getWaypointType() == WaypointType.HUB
                && arrivalHubId.equals(resolvedWaypoints.getLast().getHubId())
                && (resolvedWaypoints.getLast().getStopoverType() == null
                        || resolvedWaypoints.getLast().getStopoverType() == StopoverType.NONE);
        if (!hasDepTerminal && depHub.latitude() != null && depHub.longitude() != null) {
            finalWaypoints.add(MissionRouteSupport.buildTerminalHubWaypoint(savedMission, depHub, 1, true));
        }
        finalWaypoints.addAll(resolvedWaypoints);
        if (!hasArrTerminal && arrHub.latitude() != null && arrHub.longitude() != null) {
            finalWaypoints.add(MissionRouteSupport.buildTerminalHubWaypoint(
                    savedMission, arrHub, finalWaypoints.size() + 1, false));
        }
        int seq = 1;
        for (Waypoint wp : finalWaypoints) { wp.setMission(savedMission); wp.setSequence(seq++); }
        return finalWaypoints;
    }

    private List<Waypoint> resolveWaypoints(MissionBlueprintVm blueprint, Map<String, Object> values) {
        if (blueprint == null || blueprint.waypoints() == null) { return List.of(); }
        List<String> resolvedHubIds = new ArrayList<>(blueprint.waypoints().size());
        Set<String> hubIdsToFetch = new LinkedHashSet<>();
        for (WaypointBlueprintVm bp : blueprint.waypoints()) {
            String hid = bp.hubId() != null ? interpolator.interpolateText(bp.hubId(), values) : null;
            hid = (hid != null && !hid.isBlank()) ? hid : null;
            resolvedHubIds.add(hid);
            WaypointType wpType = bp.waypointType() != null ? bp.waypointType()
                    : (hid != null ? WaypointType.HUB : WaypointType.COORDINATE);
            if (wpType == WaypointType.HUB && hid != null) { hubIdsToFetch.add(hid.trim()); }
        }
        Map<String, HubBriefVm> hubsById = fetchHubs(hubIdsToFetch);
        List<Waypoint> result = new ArrayList<>(blueprint.waypoints().size());
        for (int i = 0; i < blueprint.waypoints().size(); i++) {
            result.add(buildBlueprintWaypoint(blueprint.waypoints().get(i), resolvedHubIds.get(i), i + 1, hubsById, values));
        }
        return result;
    }

    private Waypoint buildBlueprintWaypoint(
            WaypointBlueprintVm bp, String resolvedHubId, int defaultSeq,
            Map<String, HubBriefVm> hubsById, Map<String, Object> values) {
        WaypointType wpType = bp.waypointType() != null ? bp.waypointType()
                : (resolvedHubId != null ? WaypointType.HUB : WaypointType.COORDINATE);
        double[] coords = resolveWaypointCoords(bp, wpType, resolvedHubId, hubsById, values);
        Double alt = interpolator.resolveDouble(bp.altitude(), values, wpType == WaypointType.HUB ? 0.0 : 50.0);
        StopoverType stopType = wpType == WaypointType.HUB
                ? (bp.stopoverType() != null && bp.stopoverType() != StopoverType.NONE
                        ? bp.stopoverType() : StopoverType.RECHARGE)
                : StopoverType.NONE;
        return Waypoint.builder()
                .sequence(bp.sequence() != null ? bp.sequence() : defaultSeq)
                .name(bp.name() != null ? interpolator.interpolateText(bp.name(), values) : "Waypoint " + defaultSeq)
                .waypointType(wpType).latitude(coords[0]).longitude(coords[1])
                .altitude(wpType == WaypointType.HUB ? (alt != null && alt >= 0.0 ? alt : 0.0)
                        : (alt != null && alt > 0.0 ? alt : 50.0))
                .speedToWaypoint(interpolator.resolveDouble(bp.speedToWaypoint(), values, null))
                .headingAtWaypoint(bp.headingAtWaypoint()).turnRadius(bp.turnRadius())
                .hubId(wpType == WaypointType.HUB ? resolvedHubId : null).stopoverType(stopType)
                .groundTimeMinutes(wpType == WaypointType.HUB
                        ? (bp.groundTimeMinutes() != null ? bp.groundTimeMinutes() : stopType.getDefaultGroundTimeMinutes())
                        : null)
                .payloadDeltaKg(bp.payloadDeltaKg() != null ? bp.payloadDeltaKg() : 0.0)
                .hoverDurationSec(bp.hoverDuration() != null ? bp.hoverDuration() : 0)
                .waitForConfirmation(Boolean.TRUE.equals(bp.waitForConfirmation()))
                .actions(bp.actions() != null ? new HashMap<>(bp.actions()) : null)
                .conditions(bp.conditions() != null ? new HashMap<>(bp.conditions()) : null)
                .build();
    }

    private Map<String, HubBriefVm> fetchHubs(Set<String> hubIds) {
        if (hubIds.isEmpty()) { return Map.of(); }
        if (hubIds.size() == 1) {
            String onlyId = hubIds.iterator().next();
            return hubClientService.getHubById(onlyId).map(h -> Map.of(onlyId, h)).orElseGet(Map::of);
        }
        return hubClientService.getHubsByIds(hubIds);
    }

    private double[] resolveWaypointCoords(
            WaypointBlueprintVm bp, WaypointType wpType, String resolvedHubId,
            Map<String, HubBriefVm> hubsById, Map<String, Object> values) {
        if (wpType == WaypointType.HUB && resolvedHubId != null) {
            HubBriefVm hub = hubsById.get(resolvedHubId.trim());
            if (hub != null && hub.latitude() != null && hub.longitude() != null) {
                return new double[] { hub.latitude(), hub.longitude() };
            }
        }
        double[] coords = interpolator.resolveLatLon(bp.latitude(), bp.longitude(), values);
        if (coords == null) {
            throw new BadRequestException(MessageCode.INVALID_COORDINATES);
        }
        return coords;
    }

    private String resolveHubId(String explicitHubId, Object variableHubValue, Waypoint anchorWaypoint) {
        if (explicitHubId != null && !explicitHubId.isBlank()) {
            return explicitHubId.trim();
        }
        String fromVar = interpolator.asString(variableHubValue);
        if (fromVar != null && !fromVar.isBlank()) {
            return fromVar.trim();
        }
        if (anchorWaypoint != null && anchorWaypoint.getLatitude() != null && anchorWaypoint.getLongitude() != null) {
            return interpolator.findNearestHubId(
                    anchorWaypoint.getLatitude(), anchorWaypoint.getLongitude(),
                    MissionDomainMapper.toHubNodes(hubClientService.getActiveHubs()));
        }
        return null;
    }
}
