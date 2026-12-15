package com.utm.registry.airspace.api.viewmodel.check;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.ZonedDateTime;
import java.util.List;

@Schema(description = "Payload for multi-waypoint flight path airspace conflict check")
public record AirspaceCheckPathVm(
        @Schema(description = "Ordered list of 3D waypoint coordinates representing the flight route")
        @NotEmpty(message = "Points list cannot be empty")
        @Size(min = 2, message = "Trajectory path must contain at least 2 points")
        List<@Valid AirspaceCheckPointVm> points,

        @Schema(description = "Sampling interval step in meters (m) along polyline segments", example = "200.0", defaultValue = "200.0")
        @Positive(message = "Sampling interval spacingM must be positive")
        Double spacingM,

        @Schema(description = "Optional start of flight time window for 4D effective-window checks")
        ZonedDateTime windowStart,

        @Schema(description = "Optional end of flight time window for 4D effective-window checks")
        ZonedDateTime windowEnd
) {
    public AirspaceCheckPathVm(List<AirspaceCheckPointVm> points, Double spacingM) {
        this(points, spacingM, null, null);
    }

    public Double spacingM() {
        return (spacingM != null && spacingM > 0) ? spacingM : 200.0;
    }
}
