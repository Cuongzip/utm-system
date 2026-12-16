package com.utm.registry.airspace.api.viewmodel.check;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

@Schema(description = "Payload for batch 3D/4D point airspace compliance checks")
public record AirspaceCheckBatchVm(
        @Schema(description = "Ordered list of 3D/4D point compliance check requests (max 500)")
        @NotNull(message = "Points list is required")
        @Size(max = 500, message = "Batch size must not exceed 500 points")
        List<@NotNull(message = "Point entry is required") @Valid AirspaceCheckVm> points
) {
}
