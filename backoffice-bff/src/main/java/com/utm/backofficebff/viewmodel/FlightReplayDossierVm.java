package com.utm.backofficebff.viewmodel;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Schema(description = "Aggregated flight replay dossier combining flight plan, conformance, telemetry, commands, airspace, safety events, and referenced assets")
public record FlightReplayDossierVm(
        @Schema(description = "Flight detail record from flight-ops-service")
        Map<String, Object> flight,
        @Schema(description = "Latest 4D conformance snapshot from flight-ops-service when available")
        Map<String, Object> conformance,
        @Schema(description = "Historical telemetry track breadcrumbs from telemetry-gateway-service")
        List<Map<String, Object>> telemetry,
        @Schema(description = "Tactical C2 commands associated with the flight from registry-service")
        List<Map<String, Object>> commands,
        @Schema(description = "Active airspace zones from registry-service")
        List<Map<String, Object>> airspaceZones,
        @Schema(description = "Recorded separation conflicts involving the flight from safety-service")
        List<Map<String, Object>> conflicts,
        @Schema(description = "Recorded emergency incidents involving the flight from safety-service")
        List<Map<String, Object>> incidents,
        @Schema(description = "Assigned drone profile from registry-service when available")
        Map<String, Object> drone,
        @Schema(description = "Referenced vertiport hub profiles (departure, arrival, landing, or divert targets)")
        List<Map<String, Object>> hubs,
        @Schema(description = "Secondary upstream sources that failed or timed out during aggregation")
        List<String> degradedSources,
        @Schema(description = "Timestamp when this replay dossier was assembled")
        Instant asOf
) {
}
