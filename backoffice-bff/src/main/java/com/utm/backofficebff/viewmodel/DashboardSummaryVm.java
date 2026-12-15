package com.utm.backofficebff.viewmodel;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Operational KPI counts derived from the dashboard snapshot")
public record DashboardSummaryVm(
        @Schema(description = "Total flights in snapshot")
        int totalFlights,
        @Schema(description = "Airborne or diverted active flights")
        int activeFlights,
        @Schema(description = "Total registered vertiport hubs")
        int totalHubs,
        @Schema(description = "Hubs currently online/active")
        int onlineHubs,
        @Schema(description = "Total registered UAV units")
        int totalDrones,
        @Schema(description = "Active unresolved separation conflicts")
        int activeConflicts,
        @Schema(description = "Active emergency incidents")
        int activeIncidents,
        @Schema(description = "Active operational alerts")
        int activeAlerts,
        @Schema(description = "Active meteorological SIGMET advisories")
        int weatherAlerts
) {
}
