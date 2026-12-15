package com.utm.flightops.mission.api.viewmodel.execution;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.mission.domain.model.ExecutionMode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Comprehensive dry-run multi-leg execution plan for a mission")
public record MissionExecutionPlanVm(
        String missionId,
        String missionName,
        ExecutionMode recommendedMode,
        int totalLegs,
        double totalDistanceMeters,
        long totalDurationSeconds,
        double totalEnergyWh,
        boolean feasible,
        List<String> warnings,
        List<PlannedLegVm> legs,
        List<LocalizedMessageVm> warningMessages
) {
    public MissionExecutionPlanVm {
        warningMessages = warningMessages != null ? List.copyOf(warningMessages) : List.of();
    }

    public MissionExecutionPlanVm(
            String missionId,
            String missionName,
            ExecutionMode recommendedMode,
            int totalLegs,
            double totalDistanceMeters,
            long totalDurationSeconds,
            double totalEnergyWh,
            boolean feasible,
            List<String> warnings,
            List<PlannedLegVm> legs
    ) {
        this(missionId, missionName, recommendedMode, totalLegs, totalDistanceMeters,
                totalDurationSeconds, totalEnergyWh, feasible, warnings, legs, List.of());
    }
}
