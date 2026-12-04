package com.utm.intelligence.benchmark;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class BenchmarkConfig {

    private BenchmarkConfig() {
    }

    public enum AblationMode {
        BASELINE,
        ACAS_ONLY,
        TWO_LAYER_DETERMINISTIC,
        TWO_LAYER_HYBRID_AI
    }

    public record ScenarioParams(
            AblationMode mode,
            int uavCount,
            long seed,
            int durationSec,
            double windSpeedMs,
            double windGustMs,
            boolean enableDynamicNfz,
            int adsbCount,
            double gpsNoiseSigmaM,
            int c2LatencyMinSec,
            int c2LatencyMaxSec,
            boolean uncertaintyTubeEnabled,
            boolean aStarEnabled,
            String scenarioTag
    ) {
    }

    public record RunMetrics(
            String scenarioTag,
            AblationMode mode,
            int uavCount,
            long seed,
            double windSpeedMs,
            double gpsNoiseSigmaM,
            int c2LatencyMaxSec,
            boolean uncertaintyTubeEnabled,
            boolean aStarEnabled,
            int nmacCount,
            int losCount,
            int nfzBreachCount,
            int adsbBreachCount,
            int layer1ResolvedCount,
            int acasRaTriggerCount,
            double layer1InterceptionRatePct,
            double minObservedSeparationM,
            double meanDelaySec,
            double p95DelaySec,
            double meanDeltaWh,
            double meanDeltaSocPct,
            double meanExtraDistanceKm,
            double missionCompletionRatePct,
            double tickLatencyP50Ms,
            double tickLatencyP95Ms,
            double tickLatencyP99Ms,
            double autoAtcExecLatencyP50Ms,
            double autoAtcExecLatencyP95Ms,
            double coldLlmLatencyP50Ms,
            double cacheHitRatePct
    ) {
        public static String csvHeader() {
            return String.join(",",
                    "scenario_tag",
                    "mode",
                    "uav_count",
                    "seed",
                    "wind_speed_ms",
                    "gps_noise_sigma_m",
                    "c2_latency_max_sec",
                    "uncertainty_tube_enabled",
                    "astar_enabled",
                    "nmac_count",
                    "los_count",
                    "nfz_breach_count",
                    "adsb_breach_count",
                    "layer1_resolved_count",
                    "acas_ra_trigger_count",
                    "layer1_interception_rate_pct",
                    "min_observed_separation_m",
                    "mean_delay_sec",
                    "p95_delay_sec",
                    "mean_delta_wh",
                    "mean_delta_soc_pct",
                    "mean_extra_distance_km",
                    "mission_completion_rate_pct",
                    "tick_latency_p50_ms",
                    "tick_latency_p95_ms",
                    "tick_latency_p99_ms",
                    "auto_atc_exec_latency_p50_ms",
                    "auto_atc_exec_latency_p95_ms",
                    "cold_llm_latency_p50_ms",
                    "cache_hit_rate_pct");
        }

        public String toCsvRow() {
            return String.format(Locale.US,
                    "%s,%s,%d,%d,%.2f,%.2f,%d,%b,%b,%d,%d,%d,%d,%d,%d,%.3f,%.2f,%.3f,%.3f,%.4f,%.4f,%.5f,%.2f,%.4f,%.4f,%.4f,%.4f,%.4f,%.2f,%.2f",
                    scenarioTag,
                    mode.name(),
                    uavCount,
                    seed,
                    windSpeedMs,
                    gpsNoiseSigmaM,
                    c2LatencyMaxSec,
                    uncertaintyTubeEnabled,
                    aStarEnabled,
                    nmacCount,
                    losCount,
                    nfzBreachCount,
                    adsbBreachCount,
                    layer1ResolvedCount,
                    acasRaTriggerCount,
                    layer1InterceptionRatePct,
                    minObservedSeparationM,
                    meanDelaySec,
                    p95DelaySec,
                    meanDeltaWh,
                    meanDeltaSocPct,
                    meanExtraDistanceKm,
                    missionCompletionRatePct,
                    tickLatencyP50Ms,
                    tickLatencyP95Ms,
                    tickLatencyP99Ms,
                    autoAtcExecLatencyP50Ms,
                    autoAtcExecLatencyP95Ms,
                    coldLlmLatencyP50Ms,
                    cacheHitRatePct);
        }
    }

    public static double percentile(List<Double> values, double percentile) {
        if (values == null || values.isEmpty()) {
            return 0.0;
        }
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        if (sorted.size() == 1) {
            return sorted.getFirst();
        }
        double rank = (Math.max(0.0, Math.min(100.0, percentile)) / 100.0) * (sorted.size() - 1);
        int low = (int) Math.floor(rank);
        int high = (int) Math.ceil(rank);
        if (low == high) {
            return sorted.get(low);
        }
        double frac = rank - low;
        return sorted.get(low) * (1.0 - frac) + sorted.get(high) * frac;
    }
}
