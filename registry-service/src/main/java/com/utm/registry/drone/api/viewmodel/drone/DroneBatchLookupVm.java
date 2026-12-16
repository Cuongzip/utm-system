package com.utm.registry.drone.api.viewmodel.drone;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "Request payload for batch drone lookup by IDs")
public record DroneBatchLookupVm(
        @Schema(description = "List of drone UUIDs to fetch (max 200)")
        @NotNull(message = "Drone IDs list is required")
        @Size(max = 200, message = "Batch size must not exceed 200 IDs")
        List<@NotBlank(message = "Drone ID must not be blank") String> ids
) {
}
