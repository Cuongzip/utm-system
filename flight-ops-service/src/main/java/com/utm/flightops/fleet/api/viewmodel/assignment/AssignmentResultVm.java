package com.utm.flightops.fleet.api.viewmodel.assignment;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;

import java.util.List;

public record AssignmentResultVm(
        boolean success,
        FleetAssignmentVm assignment,
        DroneClientVm selectedDrone,
        List<AlternativeDroneVm> alternatives,
        String reason,
        LocalizedMessageVm reasonMessage
) {
    public AssignmentResultVm(
            boolean success,
            FleetAssignmentVm assignment,
            DroneClientVm selectedDrone,
            List<AlternativeDroneVm> alternatives,
            String reason
    ) {
        this(success, assignment, selectedDrone, alternatives, reason, null);
    }
}
