package com.utm.flightops.mission.infrastructure.mapper;

import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPostVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionPutVm;
import com.utm.flightops.mission.api.viewmodel.mission.MissionVm;
import com.utm.flightops.mission.api.viewmodel.waypoint.WaypointVm;
import org.mapstruct.BeanMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.MappingTarget;
import org.mapstruct.Named;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

import java.util.List;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE, builder = @Builder(disableBuilder = true))
public interface MissionMapper {

    @Mapping(target = "missionId", source = "mission.id")
    @Mapping(target = "warning", ignore = true)
    @Mapping(target = "hub", ignore = true)
    WaypointVm toWaypointVm(Waypoint entity);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "status", constant = "DRAFT")
    @Mapping(target = "waypoints", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    @Mapping(target = "name", source = "name", qualifiedByName = "trimString")
    @Mapping(target = "description", source = "description", qualifiedByName = "trimString")
    @Mapping(target = "droneId", source = "droneId", qualifiedByName = "missionTrimBlankToNull")
    @Mapping(target = "pilotId", source = "pilotId", qualifiedByName = "missionTrimBlankToNull")
    @Mapping(target = "recurringPattern", source = "recurringPattern", qualifiedByName = "missionTrimBlankToNull")
    @Mapping(target = "scheduleType", source = "scheduleType", defaultExpression = "java(com.utm.flightops.mission.domain.model.MissionScheduleType.IMMEDIATE)")
    @Mapping(target = "payloadWeightKg", source = "payloadWeightKg", defaultExpression = "java(0.0)")
    @Mapping(target = "flightType", source = "flightType", defaultExpression = "java(com.utm.flightops.mission.domain.model.FlightType.DELIVERY)")
    @Mapping(target = "operationCategory", source = "operationCategory", defaultExpression = "java(com.utm.flightops.mission.domain.model.OperationCategory.SPECIFIC)")
    @Mapping(target = "vlosMode", source = "vlosMode", defaultExpression = "java(com.utm.flightops.mission.domain.model.VisualLineOfSightMode.BVLOS)")
    @Mapping(target = "lostC2LinkProcedure", source = "lostC2LinkProcedure", defaultExpression = "java(com.utm.flightops.mission.domain.model.LostC2LinkProcedure.RETURN_TO_HOME)")
    @Mapping(target = "priority", source = "priority", defaultValue = "0")
    @Mapping(target = "specialOperation", source = "specialOperation", defaultValue = "false")
    Mission toEntity(MissionPostVm postVm);

    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "waypoints", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    @Mapping(target = "name", source = "name", qualifiedByName = "trimString")
    @Mapping(target = "description", source = "description", qualifiedByName = "trimString")
    @Mapping(target = "droneId", source = "droneId", qualifiedByName = "missionTrimBlankToNull")
    @Mapping(target = "pilotId", source = "pilotId", qualifiedByName = "missionTrimBlankToNull")
    @Mapping(target = "recurringPattern", source = "recurringPattern", qualifiedByName = "missionTrimBlankToNull")
    void updateEntityFromVm(MissionPutVm putVm, @MappingTarget Mission entity);

    @Mapping(target = "waypointCount", expression = "java(entity.getWaypoints() != null ? entity.getWaypoints().size() : 0)")
    @Mapping(target = "estimatedDistanceMeters", source = "estimatedDistance")
    @Mapping(target = "departureHub", ignore = true)
    @Mapping(target = "arrivalHub", ignore = true)
    @Mapping(target = "waypoints", source = "waypoints")
    MissionVm toVm(Mission entity);

    List<MissionVm> toVmList(List<Mission> entities);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "code", ignore = true)
    @Mapping(target = "waypoints", ignore = true)
    @Mapping(target = "scheduledAt", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    Mission cloneEntity(Mission original);

    @Mapping(target = "id", source = "entity.id")
    @Mapping(target = "code", source = "entity.code")
    @Mapping(target = "name", source = "entity.name")
    @Mapping(target = "description", source = "entity.description")
    @Mapping(target = "payloadWeightKg", source = "entity.payloadWeightKg")
    @Mapping(target = "departureHubId", source = "entity.departureHubId")
    @Mapping(target = "arrivalHubId", source = "entity.arrivalHubId")
    @Mapping(target = "droneId", source = "entity.droneId")
    @Mapping(target = "pilotId", source = "entity.pilotId")
    @Mapping(target = "scheduleType", source = "entity.scheduleType")
    @Mapping(target = "scheduledAt", source = "entity.scheduledAt")
    @Mapping(target = "status", source = "entity.status")
    @Mapping(target = "waypointCount", source = "waypointCount")
    @Mapping(target = "estimatedDistanceMeters", source = "estimatedDistanceMeters")
    @Mapping(target = "waypoints", source = "waypoints")
    @Mapping(target = "departureHub", source = "departureHub")
    @Mapping(target = "arrivalHub", source = "arrivalHub")
    @Mapping(target = "createdOn", source = "entity.createdOn")
    @Mapping(target = "createdBy", source = "entity.createdBy")
    @Mapping(target = "lastModifiedOn", source = "entity.lastModifiedOn")
    @Mapping(target = "lastModifiedBy", source = "entity.lastModifiedBy")
    @Mapping(target = "recurringPattern", source = "entity.recurringPattern")
    @Mapping(target = "triggerConditions", source = "entity.triggerConditions")
    @Mapping(target = "requiredCapabilities", source = "entity.requiredCapabilities")
    @Mapping(target = "feasibilityOverride", source = "entity.feasibilityOverride")
    @Mapping(target = "templateId", source = "entity.templateId")
    @Mapping(target = "templateVersion", source = "entity.templateVersion")
    @Mapping(target = "estimatedDistance", expression = "java(estimatedDistanceMeters != null ? estimatedDistanceMeters : entity.getEstimatedDistance())")
    @Mapping(target = "estimatedDuration", source = "entity.estimatedDuration")
    @Mapping(target = "flightType", source = "entity.flightType")
    @Mapping(target = "operationCategory", source = "entity.operationCategory")
    @Mapping(target = "vlosMode", source = "entity.vlosMode")
    @Mapping(target = "lostC2LinkProcedure", source = "entity.lostC2LinkProcedure")
    @Mapping(target = "priority", source = "entity.priority")
    @Mapping(target = "specialOperation", source = "entity.specialOperation")
    MissionVm toVm(Mission entity, Integer waypointCount, Double estimatedDistanceMeters,
            List<com.utm.flightops.mission.api.viewmodel.waypoint.WaypointVm> waypoints,
            com.utm.flightops.mission.api.viewmodel.client.HubBriefVm departureHub,
            com.utm.flightops.mission.api.viewmodel.client.HubBriefVm arrivalHub);

    @Named("trimString")
    default String trimString(String value) {
        return value != null ? value.trim() : null;
    }

    @Named("missionTrimBlankToNull")
    default String missionTrimBlankToNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }
}
