package com.utm.backofficebff.viewmodel;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Compact business code, display name, and status summary for a referenced entity")
public record EntityCodeEntryVm(
        @Schema(description = "Entity UUID")
        String id,
        @Schema(description = "Human-readable business code (flightNumber, registrationNumber, or hub code)")
        String code,
        @Schema(description = "Human-readable display name or model fallback")
        String name,
        @Schema(description = "Current operational status when available")
        String status
) {
}
