package com.utm.fleet.api.viewmodel.assignment;

public record RejectAssignmentPostVm(
        String reason,
        String alternativeDroneId
) {
}
