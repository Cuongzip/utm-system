package com.utm.registry.hub.api.viewmodel;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "Request payload for batch hub lookup by IDs")
public record HubBatchLookupVm(
        @Schema(description = "List of hub UUIDs to fetch (max 200)")
        @NotNull(message = "Hub IDs list is required")
        @Size(max = 200, message = "Batch size must not exceed 200 IDs")
        List<@NotBlank(message = "Hub ID must not be blank") String> ids
) {
}
