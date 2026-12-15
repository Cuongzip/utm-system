package com.utm.flightops.flight.api.viewmodel.flight;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Result of a flight-orchestrated contingency maneuver (RTH, alternate-hub DIVERT, or immediate LAND)")
public record FlightContingencyActionVm(
        @Schema(description = "Updated flight state with persisted contingencyRoute")
        FlightVm flight,

        @Schema(description = "Actual maneuver executed: rth, divert, or land", example = "rth")
        String executedAction,

        @Schema(description = "Corridor generation mode: backtrack, direct, divert, or land", example = "backtrack")
        String routeMode,

        @Schema(description = "Target vertiport hub UUID when landing at a hub")
        String targetHubId,

        @Schema(description = "Target vertiport hub code when available", example = "HUB-SGN-D7")
        String targetHubCode,

        @Schema(description = "Whether dynamic airspace check verified the executed corridor clear")
        boolean airspaceVerified,

        @Schema(description = "Whether 4D trajectory deconfliction verified the executed corridor clear")
        boolean trajectoryDeconflicted,

        @Schema(description = "Vertical separation offset applied in meters (e.g. +20 or -20) to resolve head-on 4D corridor conflict", example = "0.0")
        double altitudeOffsetM,

        @Schema(description = "Estimated remaining battery margin (%) after landing with 10% safety reserve", example = "42.5")
        Double energyMarginPct,

        @Schema(description = "Pre-declared Lost C2 Link procedure from EU 2021/664 Annex IV", example = "return_to_home")
        String declaredLostC2Procedure,

        @Schema(description = "Whether a C2 command carrying the validated waypoints was dispatched to drone-service")
        boolean commandDispatched,

        @Schema(description = "Human-readable English summary of the contingency evaluation")
        String summary,

        @Schema(description = "Structured localized message for frontend rendering")
        LocalizedMessageVm summaryMessage
) {
}
