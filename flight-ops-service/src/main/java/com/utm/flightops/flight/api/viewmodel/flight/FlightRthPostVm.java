package com.utm.flightops.flight.api.viewmodel.flight;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Request payload to initiate a standards-compliant Return-to-Home (RTH) maneuver")
public record FlightRthPostVm(
        @Schema(description = "Optional operational reason for initiating RTH", example = "Operator requested return to departure vertiport")
        String reason,

        @Schema(description = "When true (default), automatically divert to an airspace-clear alternate vertiport or land if RTH to departure hub is unsafe", example = "true")
        Boolean allowSafeFallback
) {
    public boolean isSafeFallbackAllowed() {
        return !Boolean.FALSE.equals(allowSafeFallback);
    }
}
