package com.utm.fleet.viewmodel.assignment;

import com.utm.fleet.viewmodel.client.DroneClientVm;

import java.util.List;

public record AssignmentResultVm(
        boolean success,
        FleetAssignmentVm assignment,
        DroneClientVm selectedDrone,
        List<AlternativeDroneVm> alternatives,
        String reason
) {
}
