package com.utm.fleet.viewmodel.assignment;

public record RejectAssignmentPostVm(
        String reason,
        String alternativeDroneId
) {
}
