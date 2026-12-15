package com.utm.flightops.fleet.api.viewmodel.assignment;

import io.swagger.v3.oas.annotations.media.Schema;

public record AssignDronePostVm(
        @Schema(description = "Mission UUID to assign a drone for")
        String missionId,
        @Schema(description = "Optional operator-selected Drone UUID override")
        String operatorOverride
) {
}
