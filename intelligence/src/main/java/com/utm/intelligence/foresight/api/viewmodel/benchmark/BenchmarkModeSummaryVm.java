package com.utm.intelligence.foresight.api.viewmodel.benchmark;

import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.AblationMode;

public record BenchmarkModeSummaryVm(
        AblationMode mode,
        int completedSeeds,
        double meanNmac,
        double meanLos,
        double meanNfzBreach,
        double meanAdsbBreach,
        double meanLayer1Resolved,
        double meanAcasRa,
        double meanLayer1InterceptionPct,
        double meanDelaySec,
        double meanDeltaWh,
        double meanDeltaSocPct,
        double meanExtraDistanceM,
        double meanTickLatencyP50Ms,
        double meanTickLatencyP95Ms,
        double meanColdLlmP50Ms,
        double meanCacheHitRatePct
) {
}
