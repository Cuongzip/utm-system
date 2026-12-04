import type { useTranslations } from "next-intl";
import {
    BENCHMARK_MODE,
    BENCHMARK_MODES,
    type BenchmarkMode,
    type BenchmarkModeSummary,
    type BenchmarkRunItem,
} from "@/types";

export type BenchmarkTranslator = ReturnType<typeof useTranslations<"simulation.benchmark">>;

export function getBenchmarkModeLabel(t: BenchmarkTranslator, mode?: string): string {
    switch (mode as BenchmarkMode) {
        case BENCHMARK_MODE.BASELINE:
            return t("modeNames.BASELINE");
        case BENCHMARK_MODE.ACAS_ONLY:
            return t("modeNames.ACAS_ONLY");
        case BENCHMARK_MODE.TWO_LAYER_DETERMINISTIC:
            return t("modeNames.TWO_LAYER_DETERMINISTIC");
        case BENCHMARK_MODE.TWO_LAYER_HYBRID_AI:
            return t("modeNames.TWO_LAYER_HYBRID_AI");
        default:
            return mode ?? "UNKNOWN";
    }
}

export function getBenchmarkModeShortLabel(t: BenchmarkTranslator, mode?: string): string {
    switch (mode as BenchmarkMode) {
        case BENCHMARK_MODE.BASELINE:
            return t("modeShortNames.BASELINE");
        case BENCHMARK_MODE.ACAS_ONLY:
            return t("modeShortNames.ACAS_ONLY");
        case BENCHMARK_MODE.TWO_LAYER_DETERMINISTIC:
            return t("modeShortNames.TWO_LAYER_DETERMINISTIC");
        case BENCHMARK_MODE.TWO_LAYER_HYBRID_AI:
            return t("modeShortNames.TWO_LAYER_HYBRID_AI");
        default:
            return mode ?? "UNKNOWN";
    }
}

export function sortBenchmarkSummaries(summaries: BenchmarkModeSummary[]): BenchmarkModeSummary[] {
    const orderIndex = (mode?: string) => {
        const idx = BENCHMARK_MODES.indexOf(mode as BenchmarkMode);
        return idx >= 0 ? idx : BENCHMARK_MODES.length;
    };
    return [...summaries].sort((a, b) => orderIndex(a.mode) - orderIndex(b.mode));
}

function escapeCsvCell(value: unknown): string {
    const raw = String(value ?? "");
    if (raw.includes(",") || raw.includes('"') || raw.includes("\n")) {
        return `"${raw.replace(/"/g, '""')}"`;
    }
    return raw;
}

export function exportBenchmarkRunsCsv(runs: BenchmarkRunItem[], uavCount: number): void {
    if (runs.length === 0) return;

    const headers = [
        "mode",
        "uav_count",
        "seed",
        "nmac_count",
        "los_count",
        "nfz_breach_count",
        "adsb_breach_count",
        "layer1_resolved_count",
        "acas_ra_trigger_count",
        "layer1_interception_rate_pct",
        "mean_delay_sec",
        "mean_delta_wh",
        "mean_delta_soc_pct",
        "mean_extra_distance_km",
        "tick_latency_p50_ms",
        "tick_latency_p95_ms",
        "cold_llm_latency_p50_ms",
        "cache_hit_rate_pct",
    ];

    const rows = runs.map((item) =>
        [
            item.mode,
            item.uavCount,
            item.seed,
            item.nmacCount,
            item.losCount,
            item.nfzBreachCount,
            item.adsbBreachCount,
            item.layer1ResolvedCount,
            item.acasRaTriggerCount,
            item.layer1InterceptionRatePct?.toFixed(3),
            item.meanDelaySec?.toFixed(3),
            item.meanDeltaWh?.toFixed(4),
            item.meanDeltaSocPct?.toFixed(4),
            item.meanExtraDistanceKm?.toFixed(5),
            item.tickLatencyP50Ms?.toFixed(4),
            item.tickLatencyP95Ms?.toFixed(4),
            item.coldLlmLatencyP50Ms?.toFixed(2),
            item.cacheHitRatePct?.toFixed(2),
        ]
            .map(escapeCsvCell)
            .join(",")
    );

    const csvContent = [headers.join(","), ...rows].join("\n");
    const blob = new Blob([csvContent], { type: "text/csv;charset=utf-8;" });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = `utm_live_benchmark_${uavCount}uav.csv`;
    anchor.click();
    URL.revokeObjectURL(url);
}
