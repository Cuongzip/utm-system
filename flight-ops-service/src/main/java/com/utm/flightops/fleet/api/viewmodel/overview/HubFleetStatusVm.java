package com.utm.flightops.fleet.api.viewmodel.overview;

import java.time.ZonedDateTime;
import java.util.List;

public record HubFleetStatusVm(
        String hubId,
        String hubName,
        int totalDrones,
        int availableDrones,
        int busyDrones,
        int chargingDrones,
        int maintenanceDrones,
        List<String> droneIds,
        double capacityUtilization,
        ZonedDateTime lastUpdated
) {
}
