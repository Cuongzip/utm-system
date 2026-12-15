package com.utm.flightops.fleet.api.viewmodel.overview;

import java.util.List;

public record FleetOverviewVm(
        int totalDrones,
        int availableDrones,
        int busyDrones,
        int chargingDrones,
        int maintenanceDrones,
        int offlineDrones,
        int activeMissions,
        int pendingMissions,
        List<HubFleetStatusVm> hubStatuses,
        int fleetHealth,
        double averageFlightHours
) {
}
