"use client";

import { useMemo } from "react";
import { useTranslations } from "next-intl";
import { ChamferCard } from "@/components/ui";
import { BENCHMARK_MODES, type BenchmarkMode, type BenchmarkModeSummary } from "@/types";
import { getBenchmarkModeShortLabel, sortBenchmarkSummaries } from "./benchmarkHelpers";

interface BenchmarkComparisonChartsProps {
    summaries: BenchmarkModeSummary[];
}

const MODE_COLORS: Record<BenchmarkMode, string> = {
    BASELINE: "#d97706",
    ACAS_ONLY: "#eab308",
    TWO_LAYER_DETERMINISTIC: "#0284c7",
    TWO_LAYER_HYBRID_AI: "#059669",
};

const MODE_BADGE_CLASSES: Record<BenchmarkMode, string> = {
    BASELINE: "bg-amber-600",
    ACAS_ONLY: "bg-yellow-500",
    TWO_LAYER_DETERMINISTIC: "bg-sky-600",
    TWO_LAYER_HYBRID_AI: "bg-emerald-600",
};

const WATCHDOG_PERIOD_MS = 2000;

function isKnownMode(mode?: string): mode is BenchmarkMode {
    return BENCHMARK_MODES.includes(mode as BenchmarkMode);
}

export function BenchmarkComparisonCharts({ summaries }: BenchmarkComparisonChartsProps) {
    const t = useTranslations("simulation.benchmark");

    const orderedSummaries = useMemo(() => sortBenchmarkSummaries(summaries), [summaries]);

    const getModeColor = (mode?: string): string =>
        isKnownMode(mode) ? MODE_COLORS[mode] : "#475569";

    const getModeClass = (mode?: string): string =>
        isKnownMode(mode) ? MODE_BADGE_CLASSES[mode] : "bg-slate-600";

    const maxSafety = useMemo(() => {
        let peak = 1;
        for (const item of orderedSummaries) {
            peak = Math.max(peak, item.meanNmac ?? 0, item.meanLos ?? 0);
        }
        return peak * 1.15;
    }, [orderedSummaries]);

    const maxAcas = useMemo(() => {
        let peak = 1;
        for (const item of orderedSummaries) {
            peak = Math.max(peak, item.meanAcasRa ?? 0);
        }
        return peak;
    }, [orderedSummaries]);

    const peakP95Latency = useMemo(() => {
        let peak = 0;
        for (const item of orderedSummaries) {
            peak = Math.max(peak, item.meanTickLatencyP95Ms ?? 0);
        }
        return peak;
    }, [orderedSummaries]);

    const latencyScaleMax =
        peakP95Latency > WATCHDOG_PERIOD_MS
            ? peakP95Latency * 1.1
            : Math.max(50, peakP95Latency * 1.2);

    const budgetMarkerLeftPct =
        peakP95Latency > WATCHDOG_PERIOD_MS ? (WATCHDOG_PERIOD_MS / latencyScaleMax) * 100 : null;

    if (orderedSummaries.length === 0) {
        return null;
    }

    const svgWidth = 420;
    const svgHeight = 190;
    const padLeft = 36;
    const padRight = 14;
    const padTop = 20;
    const padBottom = 34;
    const plotWidth = svgWidth - padLeft - padRight;
    const plotHeight = svgHeight - padTop - padBottom;
    const groupWidth = plotWidth / Math.max(1, orderedSummaries.length);

    return (
        <div className="grid grid-cols-1 xl:grid-cols-3 gap-4 w-full">
            <ChamferCard size="md" className="w-full">
                <div className="p-4 flex flex-col gap-3 h-full">
                    <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-2">
                        <span className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900">
                            {t("chartSafetyTitle")}
                        </span>
                        <div className="flex items-center gap-3 text-[10px] font-mono text-slate-600">
                            <span className="inline-flex items-center gap-1">
                                <span className="w-2.5 h-2.5 rounded-xs bg-red-600 inline-block" />
                                {t("nmacLegend")}
                            </span>
                            <span className="inline-flex items-center gap-1">
                                <span className="w-2.5 h-2.5 rounded-xs bg-slate-500 inline-block" />
                                {t("losLegend")}
                            </span>
                        </div>
                    </div>

                    <div className="w-full overflow-x-auto utm-scroll">
                        <svg
                            viewBox={`0 0 ${svgWidth} ${svgHeight}`}
                            className="w-full h-auto min-w-[300px]"
                            role="img"
                            aria-label={t("chartSafetyTitle")}
                        >
                            {[0, 0.25, 0.5, 0.75, 1].map((frac) => {
                                const y = padTop + plotHeight * (1 - frac);
                                const tickVal = maxSafety * frac;
                                return (
                                    <g key={frac}>
                                        <line
                                            x1={padLeft}
                                            x2={svgWidth - padRight}
                                            y1={y}
                                            y2={y}
                                            stroke="#e2e8f0"
                                            strokeWidth={1}
                                        />
                                        <text
                                            x={padLeft - 5}
                                            y={y + 3}
                                            textAnchor="end"
                                            fontSize="9"
                                            fill="#64748b"
                                            fontFamily="monospace"
                                        >
                                            {tickVal.toFixed(tickVal >= 10 ? 0 : 1)}
                                        </text>
                                    </g>
                                );
                            })}

                            {orderedSummaries.map((item, idx) => {
                                const nmac = item.meanNmac ?? 0;
                                const los = item.meanLos ?? 0;
                                const cx = padLeft + groupWidth * idx + groupWidth / 2;
                                const barW = Math.min(26, Math.max(14, groupWidth * 0.28));
                                const gap = 4;

                                const nmacH = Math.max(
                                    nmac > 0 ? 2 : 0,
                                    (nmac / maxSafety) * plotHeight
                                );
                                const losH = Math.max(
                                    los > 0 ? 2 : 0,
                                    (los / maxSafety) * plotHeight
                                );
                                const nmacX = cx - gap / 2 - barW;
                                const losX = cx + gap / 2;
                                const nmacY = padTop + plotHeight - nmacH;
                                const losY = padTop + plotHeight - losH;

                                return (
                                    <g key={item.mode ?? idx}>
                                        <rect
                                            x={nmacX}
                                            y={nmacY}
                                            width={barW}
                                            height={nmacH}
                                            rx={2}
                                            fill="#dc2626"
                                        />
                                        <text
                                            x={nmacX + barW / 2}
                                            y={Math.max(10, nmacY - 4)}
                                            textAnchor="middle"
                                            fontSize="9"
                                            fontWeight="700"
                                            fill="#991b1b"
                                            fontFamily="monospace"
                                        >
                                            {nmac.toFixed(2)}
                                        </text>

                                        <rect
                                            x={losX}
                                            y={losY}
                                            width={barW}
                                            height={losH}
                                            rx={2}
                                            fill="#64748b"
                                        />
                                        <text
                                            x={losX + barW / 2}
                                            y={Math.max(10, losY - 4)}
                                            textAnchor="middle"
                                            fontSize="9"
                                            fontWeight="600"
                                            fill="#334155"
                                            fontFamily="monospace"
                                        >
                                            {los.toFixed(2)}
                                        </text>

                                        <text
                                            x={cx}
                                            y={svgHeight - 10}
                                            textAnchor="middle"
                                            fontSize="9.5"
                                            fontWeight="600"
                                            fill="#0f172a"
                                            fontFamily="monospace"
                                        >
                                            {getBenchmarkModeShortLabel(t, item.mode)}
                                        </text>
                                    </g>
                                );
                            })}
                        </svg>
                    </div>
                </div>
            </ChamferCard>

            <ChamferCard size="md" className="w-full">
                <div className="p-4 flex flex-col gap-3 h-full">
                    <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-2">
                        <span className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900">
                            {t("chartInterceptionTitle")}
                        </span>
                        <div className="flex items-center gap-3 text-[10px] font-mono text-slate-600">
                            <span>{t("l1Legend")}</span>
                            <span>{t("acasLegend")}</span>
                        </div>
                    </div>

                    <div className="flex flex-col gap-3.5 flex-1 justify-center">
                        {orderedSummaries.map((item, idx) => {
                            const l1 = Math.max(
                                0,
                                Math.min(100, item.meanLayer1InterceptionPct ?? 0)
                            );
                            const acas = item.meanAcasRa ?? 0;
                            const acasWidthPct =
                                maxAcas > 0
                                    ? Math.max(acas > 0 ? 4 : 0, (acas / maxAcas) * 100)
                                    : 0;

                            return (
                                <div key={item.mode ?? idx} className="flex flex-col gap-1.5">
                                    <div className="flex items-center justify-between text-xs font-mono">
                                        <span className="inline-flex items-center gap-1.5 font-semibold text-slate-800">
                                            <span
                                                className={`w-2 h-2 rounded-xs ${getModeClass(item.mode)}`}
                                            />
                                            {getBenchmarkModeShortLabel(t, item.mode)}
                                        </span>
                                        <span className="text-[11px] tabular-nums text-slate-600">
                                            <strong className="text-slate-900">
                                                {l1.toFixed(1)}%
                                            </strong>{" "}
                                            · RA{" "}
                                            <strong className="text-slate-900">
                                                {acas.toFixed(1)}
                                            </strong>
                                        </span>
                                    </div>
                                    <div className="grid grid-cols-2 gap-2">
                                        <div
                                            className="h-2.5 rounded-sm bg-slate-100 overflow-hidden"
                                            title={`${t("l1Legend")}: ${l1.toFixed(1)}%`}
                                        >
                                            <div
                                                className="h-full rounded-sm transition-[width]"
                                                style={{
                                                    width: `${l1}%`,
                                                    backgroundColor: getModeColor(item.mode),
                                                }}
                                            />
                                        </div>
                                        <div
                                            className="h-2.5 rounded-sm bg-slate-100 overflow-hidden"
                                            title={`${t("acasLegend")}: ${acas.toFixed(2)}`}
                                        >
                                            <div
                                                className="h-full rounded-sm bg-amber-500 transition-[width]"
                                                style={{ width: `${acasWidthPct}%` }}
                                            />
                                        </div>
                                    </div>
                                </div>
                            );
                        })}
                    </div>
                </div>
            </ChamferCard>

            <ChamferCard size="md" className="w-full">
                <div className="p-4 flex flex-col gap-3 h-full">
                    <div className="flex flex-wrap items-center justify-between gap-2 border-b border-slate-100 pb-2">
                        <span className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900">
                            {t("chartLatencyTitle")}
                        </span>
                        <span className="text-[10px] font-mono text-slate-500">
                            {t("watchdogBudgetLine")}
                        </span>
                    </div>

                    <div className="flex flex-col gap-3.5 flex-1 justify-center">
                        {orderedSummaries.map((item, idx) => {
                            const p50 = item.meanTickLatencyP50Ms ?? 0;
                            const p95 = item.meanTickLatencyP95Ms ?? 0;
                            const delaySec = item.meanDelaySec ?? 0;
                            const dWh = item.meanDeltaWh ?? 0;
                            const hitPct = item.meanCacheHitRatePct ?? 0;
                            const p95WidthPct = Math.min(
                                100,
                                Math.max(p95 > 0 ? 3 : 0, (p95 / latencyScaleMax) * 100)
                            );
                            const overBudget = p95 > WATCHDOG_PERIOD_MS;

                            return (
                                <div key={item.mode ?? idx} className="flex flex-col gap-1">
                                    <div className="flex items-center justify-between gap-2 text-xs font-mono">
                                        <span className="font-semibold text-slate-800">
                                            {getBenchmarkModeShortLabel(t, item.mode)}
                                        </span>
                                        <span className="inline-flex items-center gap-1.5 text-[11px] tabular-nums text-slate-600">
                                            <span>
                                                p50 {p50.toFixed(1)}ms · p95{" "}
                                                <strong
                                                    className={
                                                        overBudget
                                                            ? "text-red-600"
                                                            : "text-slate-900"
                                                    }
                                                >
                                                    {p95.toFixed(1)}ms
                                                </strong>
                                            </span>
                                            {p95 > 0 && (
                                                <span
                                                    className={`text-[10px] font-bold ${
                                                        overBudget
                                                            ? "text-red-600"
                                                            : "text-emerald-700"
                                                    }`}
                                                >
                                                    {overBudget
                                                        ? t("overBudgetTag")
                                                        : t("withinBudgetTag")}
                                                </span>
                                            )}
                                        </span>
                                    </div>
                                    <div className="relative h-2.5 w-full rounded-sm bg-slate-100 overflow-hidden">
                                        <div
                                            className={`h-full rounded-sm transition-[width] ${
                                                overBudget ? "bg-red-500" : "bg-sky-600"
                                            }`}
                                            style={{ width: `${p95WidthPct}%` }}
                                        />
                                        {budgetMarkerLeftPct !== null && (
                                            <div
                                                className="absolute inset-y-0 border-l-2 border-dashed border-red-700"
                                                style={{ left: `${budgetMarkerLeftPct}%` }}
                                                title={t("watchdogBudgetLine")}
                                            />
                                        )}
                                    </div>
                                    <div className="flex flex-wrap items-center gap-3 text-[10px] font-mono text-slate-500 tabular-nums">
                                        <span>Δt: {delaySec.toFixed(1)}s</span>
                                        <span>ΔE: {dWh.toFixed(2)}Wh</span>
                                        {hitPct > 0 && <span>Cache: {hitPct.toFixed(1)}%</span>}
                                    </div>
                                </div>
                            );
                        })}
                    </div>
                </div>
            </ChamferCard>
        </div>
    );
}
