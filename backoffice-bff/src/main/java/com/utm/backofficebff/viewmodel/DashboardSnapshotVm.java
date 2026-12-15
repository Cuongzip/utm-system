package com.utm.backofficebff.viewmodel;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Schema(description = "Aggregated operations dashboard snapshot for tactical map and KPI strips")
public record DashboardSnapshotVm(
        @Schema(description = "All flights for operational log and status tracking")
        List<Map<String, Object>> flights,
        @Schema(description = "Filtered airborne/diverted active flights")
        List<Map<String, Object>> activeFlights,
        @Schema(description = "Registered vertiport hubs from registry-service")
        List<Map<String, Object>> hubs,
        @Schema(description = "Registered drones from registry-service")
        List<Map<String, Object>> drones,
        @Schema(description = "Airspace geofence zones from registry-service")
        List<Map<String, Object>> airspaceZones,
        @Schema(description = "Active separation conflicts from safety-service")
        List<Map<String, Object>> activeConflicts,
        @Schema(description = "Active emergency incidents from safety-service")
        List<Map<String, Object>> activeIncidents,
        @Schema(description = "Active operational alerts from safety-service")
        List<Map<String, Object>> activeAlerts,
        @Schema(description = "Active aviation weather advisories (SIGMET) from external-ais-ai-service")
        List<Map<String, Object>> weatherAlerts,
        @Schema(description = "Pre-computed KPI summary counters")
        DashboardSummaryVm summary,
        @Schema(description = "Upstream sources that failed or timed out during aggregation")
        List<String> degradedSources,
        @Schema(description = "Timestamp when this dashboard snapshot was assembled")
        Instant asOf
) {
}
