package com.utm.registry.airspace.api.viewmodel.check;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Ordered results of a batch 3D/4D point airspace compliance check")
public record AirspaceCheckBatchResultVm(
        @Schema(description = "Compliance results matching the exact order of input points")
        List<AirspaceCheckResultVm> results
) {
}
