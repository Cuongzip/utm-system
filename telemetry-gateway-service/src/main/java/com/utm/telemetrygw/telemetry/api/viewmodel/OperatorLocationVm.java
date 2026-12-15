package com.utm.telemetrygw.telemetry.api.viewmodel;

import com.utm.telemetrygw.telemetry.domain.model.OperatorLocationAltitudeType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

@Schema(description = "Remote pilot / operator position per ASTM F3411-22a")
public record OperatorLocationVm(
        @Schema(description = "Operator WGS84 latitude", example = "10.7769")
        @DecimalMin(value = "-90.0", message = "Operator latitude must be >= -90")
        @DecimalMax(value = "90.0", message = "Operator latitude must be <= 90")
        Double latitude,

        @Schema(description = "Operator WGS84 longitude", example = "106.7009")
        @DecimalMin(value = "-180.0", message = "Operator longitude must be >= -180")
        @DecimalMax(value = "180.0", message = "Operator longitude must be <= 180")
        Double longitude,

        @Schema(description = "Operator WGS84 altitude HAE in meters (sentinel -1000 normalizes to null)", example = "12.5")
        Double altitudeM,

        @Schema(description = "Operator altitude reference source", example = "takeoff")
        OperatorLocationAltitudeType altitudeType
) {}
