package com.utm.intelligence.viewmodel.benchmark;

import com.utm.intelligence.benchmark.BenchmarkConfig.AblationMode;

public record BenchmarkRunItemVm(
        AblationMode mode,
        int uavCount,
        long seed,
        int nmacCount,
        int losCount,
        int nfzBreachCount,
        int adsbBreachCount,
        int layer1ResolvedCount,
        int acasRaTriggerCount,
        double layer1InterceptionRatePct,
        double meanDelaySec,
        double meanDeltaWh,
        double meanDeltaSocPct,
        double meanExtraDistanceKm,
        double tickLatencyP50Ms,
        double tickLatencyP95Ms,
        double coldLlmLatencyP50Ms,
        double cacheHitRatePct
) {
}
