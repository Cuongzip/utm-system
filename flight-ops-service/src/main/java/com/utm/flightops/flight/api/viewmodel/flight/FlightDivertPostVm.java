package com.utm.flightops.flight.api.viewmodel.flight;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "Request payload to divert an active flight to an alternate vertiport hub")
public record FlightDivertPostVm(
        @NotBlank(message = "Target hub ID is required")
        @Schema(description = "UUID of the destination alternate vertiport hub", example = "96683f5a-769f-44aa-b4d3-16c72f2fe0a4")
        String targetHubId,

        @Schema(description = "Optional operational reason for diversion", example = "Dynamic airspace restriction along planned corridor")
        String reason
) {
}
