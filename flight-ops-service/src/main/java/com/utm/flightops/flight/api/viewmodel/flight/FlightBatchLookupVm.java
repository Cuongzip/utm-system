package com.utm.flightops.flight.api.viewmodel.flight;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "Request payload for batch flight lookup by IDs")
public record FlightBatchLookupVm(
        @Schema(description = "List of flight UUIDs to fetch (max 200)")
        @NotNull(message = "Flight IDs list is required")
        @Size(max = 200, message = "Batch size must not exceed 200 IDs")
        List<@NotBlank(message = "Flight ID must not be blank") String> ids
) {
}
