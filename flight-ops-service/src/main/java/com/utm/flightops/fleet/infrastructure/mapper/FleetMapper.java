package com.utm.flightops.fleet.infrastructure.mapper;

import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetAssignment;
import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetConfiguration;
import com.utm.flightops.fleet.infrastructure.persistence.entity.RebalancingTask;
import com.utm.flightops.fleet.domain.model.AssignedByType;
import com.utm.flightops.fleet.domain.model.AssignmentStatus;
import com.utm.flightops.fleet.domain.model.RebalancingStatus;
import com.utm.flightops.fleet.domain.model.RebalancingTrigger;
import com.utm.flightops.fleet.api.viewmodel.assignment.AlternativeDroneVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.DroneScoreVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.FleetAssignmentVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigPostVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigPutVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetConfigurationVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetThresholdsVm;
import com.utm.flightops.fleet.api.viewmodel.config.ScoringWeightsVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.RebalancingRuleVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.RebalancingTaskVm;
import org.mapstruct.BeanMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

import java.time.ZonedDateTime;
import java.util.List;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        unmappedTargetPolicy = ReportingPolicy.IGNORE,
        builder = @Builder(disableBuilder = true),
        imports = {ScoringWeightsVm.class, FleetThresholdsVm.class, AssignmentStatus.class, ZonedDateTime.class})
public interface FleetMapper {

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "name", expression = "java(name)")
    @Mapping(target = "description", expression = "java(postVm.description())")
    @Mapping(target = "weights", expression = "java(postVm.weights() != null ? postVm.weights() : ScoringWeightsVm.balancedDefault())")
    @Mapping(target = "thresholds", expression = "java(postVm.thresholds() != null ? postVm.thresholds() : FleetThresholdsVm.balancedDefault())")
    @Mapping(target = "isPreset", constant = "false")
    @Mapping(target = "isActive", constant = "false")
    FleetConfiguration toConfigEntity(FleetConfigPostVm postVm, String name);

    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "name", ignore = true)
    @Mapping(target = "isPreset", ignore = true)
    @Mapping(target = "isActive", ignore = true)
    void updateConfigEntity(FleetConfigPutVm putVm, @MappingTarget FleetConfiguration entity);

    @Mapping(target = "isPreset", expression = "java(Boolean.TRUE.equals(entity.getIsPreset()))")
    @Mapping(target = "isActive", expression = "java(Boolean.TRUE.equals(entity.getIsActive()))")
    FleetConfigurationVm toConfigVm(FleetConfiguration entity);

    List<FleetConfigurationVm> toConfigVmList(List<FleetConfiguration> entities);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "missionId", source = "missionId")
    @Mapping(target = "droneId", source = "droneId")
    @Mapping(target = "scores", source = "scores")
    @Mapping(target = "weights", source = "weights")
    @Mapping(target = "finalScore", source = "finalScore")
    @Mapping(target = "status", expression = "java(AssignmentStatus.PENDING)")
    @Mapping(target = "assignedBy", source = "assignedBy")
    @Mapping(target = "operatorId", source = "operatorId")
    @Mapping(target = "alternativeDrones", source = "alternatives")
    @Mapping(target = "assignedAt", expression = "java(ZonedDateTime.now())")
    FleetAssignment toAssignmentEntity(
            String missionId,
            String droneId,
            DroneScoreVm scores,
            ScoringWeightsVm weights,
            double finalScore,
            AssignedByType assignedBy,
            String operatorId,
            List<AlternativeDroneVm> alternatives);

    @Mapping(target = "status", expression = "java(entity.getStatus() != null ? entity.getStatus().getValue() : null)")
    @Mapping(target = "assignedBy", expression = "java(entity.getAssignedBy() != null ? entity.getAssignedBy().getValue() : null)")
    FleetAssignmentVm toAssignmentVm(FleetAssignment entity);

    List<FleetAssignmentVm> toAssignmentVmList(List<FleetAssignment> entities);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "sourceHubId", source = "sourceHubId")
    @Mapping(target = "targetHubId", source = "targetHubId")
    @Mapping(target = "droneId", source = "droneId")
    @Mapping(target = "trigger", source = "trigger")
    @Mapping(target = "rule", source = "rule")
    @Mapping(target = "priority", source = "priority")
    @Mapping(target = "status", source = "status")
    @Mapping(target = "approvedAt", source = "approvedAt")
    @Mapping(target = "approvedBy", source = "approvedBy")
    RebalancingTask toRebalancingEntity(
            String sourceHubId,
            String targetHubId,
            String droneId,
            RebalancingTrigger trigger,
            RebalancingRuleVm rule,
            int priority,
            RebalancingStatus status,
            ZonedDateTime approvedAt,
            String approvedBy);

    @Mapping(target = "trigger", expression = "java(entity.getTrigger() != null ? entity.getTrigger().getValue() : null)")
    @Mapping(target = "status", expression = "java(entity.getStatus() != null ? entity.getStatus().getValue() : null)")
    RebalancingTaskVm toRebalancingVm(RebalancingTask entity);

    List<RebalancingTaskVm> toRebalancingVmList(List<RebalancingTask> entities);
}
