package com.utm.flightops.fleet.api.viewmodel.assignment;

public record RejectAssignmentPostVm(
        String reason,
        String alternativeDroneId
) {
}
