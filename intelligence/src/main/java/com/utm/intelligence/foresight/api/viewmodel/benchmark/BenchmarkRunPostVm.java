package com.utm.intelligence.foresight.api.viewmodel.benchmark;

import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.AblationMode;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record BenchmarkRunPostVm(
        @NotEmpty @Size(min = 1, max = 4) List<AblationMode> modes,
        @NotNull @Min(10) @Max(100) Integer uavCount,
        @NotNull @Min(1) @Max(10) Integer seeds,
        @DecimalMin("0.0") @DecimalMax("25.0") Double windSpeedMs,
        @DecimalMin("0.0") @DecimalMax("30.0") Double windGustMs,
        @DecimalMin("0.0") @DecimalMax("20.0") Double gpsNoiseSigmaM,
        @Min(0) @Max(10) Integer c2LatencyMaxSec,
        Boolean enableDynamicNfz,
        Boolean uncertaintyTubeEnabled,
        Boolean aStarEnabled
) {
}
