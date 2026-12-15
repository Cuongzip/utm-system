package com.utm.backofficebff.viewmodel;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Schema(description = "Aggregated live alerts, active/pending emergency incidents, and targeted entity code maps")
public record LiveAlertsFeedVm(
        @Schema(description = "Active operational alerts from safety-service")
        List<Map<String, Object>> alerts,
        @Schema(description = "Active emergency incidents from safety-service")
        List<Map<String, Object>> activeIncidents,
        @Schema(description = "Pending emergency confirmation queue from safety-service")
        List<Map<String, Object>> pendingIncidents,
        @Schema(description = "Resolved flight summaries keyed by flight ID for referenced alerts/incidents")
        Map<String, EntityCodeEntryVm> flights,
        @Schema(description = "Resolved drone summaries keyed by drone ID for referenced alerts/incidents")
        Map<String, EntityCodeEntryVm> drones,
        @Schema(description = "Resolved hub summaries keyed by hub ID for referenced alerts/incidents")
        Map<String, EntityCodeEntryVm> hubs,
        @Schema(description = "Upstream sources that failed or timed out during aggregation")
        List<String> degradedSources,
        @Schema(description = "Timestamp when this live feed snapshot was assembled")
        Instant asOf
) {
}
