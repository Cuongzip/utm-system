package com.utm.fleet.viewmodel.assignment;

import com.utm.fleet.viewmodel.config.ScoringWeightsVm;

import java.time.ZonedDateTime;
import java.util.List;

public record FleetAssignmentVm(
        String id,
        String missionId,
        String droneId,
        DroneScoreVm scores,
        ScoringWeightsVm weights,
        double finalScore,
        String status,
        String assignedBy,
        String operatorId,
        List<AlternativeDroneVm> alternativeDrones,
        String rejectionReason,
        ZonedDateTime assignedAt,
        ZonedDateTime completedAt,
        ZonedDateTime createdOn
) {
}
