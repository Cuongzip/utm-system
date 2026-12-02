"use client";

import { useTranslations } from "next-intl";
import {
    Play,
    Pause,
    RefreshCw,
    RotateCcw,
    CheckCircle2,
    Crosshair,
    Loader2,
    X,
} from "lucide-react";
import { ChamferCard } from "@/components/ui";
import { resolveFlightColor, type FlightColorPair } from "@/components/map";
import { cn } from "@/lib";
import type {
    ForesightPrediction,
    ForesightPredictedConflict,
    ForesightAutoResolutionEvent,
} from "@/types";

interface ForesightControlsProps {
    prediction: ForesightPrediction | null;
    simulatedPrediction: ForesightPrediction | null;
    loading: boolean;
    horizonSec: number;
    onHorizonChange: (horizon: number) => void;
    frameIndex: number;
    onFrameIndexChange: (idx: number) => void;
    isPlaying: boolean;
    onTogglePlay: () => void;
    onRefresh: () => void;
    onRunDemo: () => void;
    onResetDemo: () => void;
    isRunningDemo?: boolean;
    isResettingDemo?: boolean;
    isResolved?: boolean;
    hasOpenDirector?: boolean;
    flightColorMap?: ReadonlyMap<string, FlightColorPair>;
    autoResolveEnabled?: boolean;
    isUpdatingAutoResolve?: boolean;
    onToggleAutoResolve?: () => void;
    lastAutoResolution?: ForesightAutoResolutionEvent | null;
    selectedConflict: ForesightPredictedConflict | null;
    onSelectConflict: (conflict: ForesightPredictedConflict | null) => void;
    onClearSimulation: () => void;
    onClose: () => void;
}

export function ForesightControls({
    prediction,
    simulatedPrediction,
    loading,
    horizonSec,
    onHorizonChange,
    frameIndex,
    onFrameIndexChange,
    isPlaying,
    onTogglePlay,
    onRefresh,
    onRunDemo,
    onResetDemo,
    isRunningDemo = false,
    isResettingDemo = false,
    isResolved = false,
    hasOpenDirector = false,
    flightColorMap,
    autoResolveEnabled = true,
    isUpdatingAutoResolve = false,
    onToggleAutoResolve,
    lastAutoResolution,
    selectedConflict,
    onSelectConflict,
    onClearSimulation,
    onClose,
}: ForesightControlsProps) {
    const t = useTranslations("foresight");
    const activeData = simulatedPrediction ?? prediction;
    const frames = activeData?.frames ?? [];
    const maxIndex = Math.max(frames.length - 1, 0);
    const safeIndex = Math.min(frameIndex, maxIndex);
    const currentOffset = frames[safeIndex]?.tOffsetSec ?? 0;
    const liveConflicts = prediction?.predictedConflicts ?? [];
    const activeConflicts = activeData?.predictedConflicts ?? [];
    const displayedConflicts = simulatedPrediction ? liveConflicts : activeConflicts;
    const demoBusy = isRunningDemo || isResettingDemo;

    return (
        <div
            className={cn(
                "absolute bottom-3 left-3 z-30 pointer-events-none max-w-[calc(100%-1.5rem)]",
                hasOpenDirector ? "w-[540px] lg:max-w-[calc(100%-24.5rem)]" : "w-[560px]"
            )}
        >
            <ChamferCard
                size="sm"
                className="pointer-events-auto w-full bg-slate-700/80 p-[1px] drop-shadow-[0_12px_26px_rgba(2,6,23,0.45)]"
                innerClassName="bg-slate-950/92 backdrop-blur-md p-3 text-slate-100 flex flex-col gap-2.5"
            >
                <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2">
                        <span className="text-[11px] font-mono font-bold uppercase tracking-wider text-slate-100">
                            {t("title")}
                        </span>
                        {simulatedPrediction ? (
                            <span className="px-1.5 py-0.5 rounded-[3px] bg-cyan-500/15 border border-cyan-400/35 text-cyan-200 text-[10px] font-mono font-bold leading-none">
                                {t("previewBadge", { count: activeConflicts.length })}
                            </span>
                        ) : (
                            <span
                                className={cn(
                                    "px-1.5 py-0.5 rounded-[3px] text-[10px] font-mono font-bold leading-none border",
                                    activeConflicts.length > 0
                                        ? "bg-rose-500/15 border-rose-500/35 text-rose-200"
                                        : "bg-slate-900 border-slate-700/80 text-slate-300"
                                )}
                            >
                                {loading
                                    ? t("predicting")
                                    : t("predictedCount", { count: activeConflicts.length })}
                            </span>
                        )}
                    </div>

                    <div className="flex flex-wrap items-center gap-1.5">
                        <button
                            type="button"
                            onClick={onRunDemo}
                            disabled={demoBusy}
                            className="h-7 px-2.5 inline-flex items-center gap-1 rounded-[4px] bg-cyan-500/18 hover:bg-cyan-500/28 border border-cyan-400/45 text-[10px] font-mono font-bold text-cyan-100 transition-colors cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-cyan-300"
                        >
                            {isRunningDemo ? (
                                <Loader2 className="w-3 h-3 animate-spin" aria-hidden="true" />
                            ) : (
                                <Play className="w-3 h-3 text-cyan-300" aria-hidden="true" />
                            )}
                            <span>{t("runDemo")}</span>
                        </button>

                        <button
                            type="button"
                            onClick={onResetDemo}
                            disabled={demoBusy}
                            className="h-7 px-2 inline-flex items-center gap-1 rounded-[4px] bg-slate-900 hover:bg-slate-800 border border-slate-700/90 text-[10px] font-mono font-semibold text-slate-200 transition-colors cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-400"
                        >
                            {isResettingDemo ? (
                                <Loader2 className="w-3 h-3 animate-spin" aria-hidden="true" />
                            ) : (
                                <RotateCcw className="w-3 h-3 text-slate-400" aria-hidden="true" />
                            )}
                            <span>{t("resetDemo")}</span>
                        </button>

                        {onToggleAutoResolve && (
                            <button
                                type="button"
                                onClick={onToggleAutoResolve}
                                disabled={isUpdatingAutoResolve}
                                aria-pressed={autoResolveEnabled}
                                aria-label={t("autoToggleAria")}
                                className={cn(
                                    "h-7 px-2 inline-flex items-center gap-1 rounded-[4px] border text-[10px] font-mono font-bold transition-colors cursor-pointer disabled:opacity-50",
                                    autoResolveEnabled
                                        ? "bg-cyan-500/15 border-cyan-400/40 text-cyan-200 hover:bg-cyan-500/25"
                                        : "bg-slate-900 border-slate-700 text-slate-400 hover:text-white"
                                )}
                            >
                                <span
                                    aria-hidden="true"
                                    className={cn(
                                        "w-1.5 h-1.5 rounded-full shrink-0",
                                        autoResolveEnabled ? "bg-cyan-400" : "bg-slate-500"
                                    )}
                                />
                                <span>{autoResolveEnabled ? t("autoOn") : t("autoOff")}</span>
                            </button>
                        )}

                        <div className="h-7 flex items-center rounded-[4px] bg-slate-900 p-0.5 border border-slate-800 text-[10px] font-mono">
                            {[180, 300, 600].map((h) => (
                                <button
                                    key={h}
                                    type="button"
                                    aria-pressed={horizonSec === h}
                                    onClick={() => onHorizonChange(h)}
                                    className={cn(
                                        "h-full px-1.5 rounded-[3px] transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-400",
                                        horizonSec === h
                                            ? "bg-slate-700/90 text-white font-bold"
                                            : "text-slate-400 hover:text-slate-100"
                                    )}
                                >
                                    {t("horizonMin", { min: h / 60 })}
                                </button>
                            ))}
                        </div>

                        {simulatedPrediction && (
                            <button
                                type="button"
                                onClick={onClearSimulation}
                                className="h-7 px-2 rounded-[4px] bg-slate-900 hover:bg-slate-800 border border-slate-700 text-[10px] font-mono font-semibold text-slate-200 cursor-pointer"
                            >
                                {t("exitPreview")}
                            </button>
                        )}

                        <button
                            type="button"
                            onClick={onRefresh}
                            disabled={loading}
                            className="w-7 h-7 rounded-[4px] bg-slate-900 hover:bg-slate-800 border border-slate-800 text-slate-300 hover:text-white inline-flex items-center justify-center transition-colors cursor-pointer disabled:opacity-50"
                            title={t("refreshPrediction")}
                            aria-label={t("refreshPrediction")}
                        >
                            <RefreshCw
                                className={cn("w-3.5 h-3.5", loading && "animate-spin")}
                                aria-hidden="true"
                            />
                        </button>

                        <button
                            type="button"
                            onClick={onClose}
                            className="w-7 h-7 rounded-[4px] text-slate-400 hover:text-white hover:bg-slate-800/80 inline-flex items-center justify-center transition-colors cursor-pointer"
                            title={t("closeForesight")}
                            aria-label={t("closeForesight")}
                        >
                            <X className="w-3.5 h-3.5" aria-hidden="true" />
                        </button>
                    </div>
                </div>

                <div className="flex items-center gap-2.5">
                    <button
                        type="button"
                        onClick={onTogglePlay}
                        disabled={maxIndex === 0}
                        aria-label={isPlaying ? t("pauseTimeline") : t("playTimeline")}
                        className="w-7 h-7 rounded-[4px] bg-slate-900 hover:bg-slate-800 border border-slate-700/90 flex items-center justify-center text-slate-100 shrink-0 cursor-pointer disabled:opacity-40"
                    >
                        {isPlaying ? (
                            <Pause className="w-3.5 h-3.5" aria-hidden="true" />
                        ) : (
                            <Play className="w-3.5 h-3.5" aria-hidden="true" />
                        )}
                    </button>

                    <div className="relative flex-1 flex items-center h-6">
                        {displayedConflicts.map((c, idx) => {
                            const ratio =
                                horizonSec > 0
                                    ? Math.min(
                                          100,
                                          Math.max(
                                              0,
                                              ((c.timeToConflictSec ?? 0) / horizonSec) * 100
                                          )
                                      )
                                    : 0;
                            return (
                                <span
                                    key={c.id ?? idx}
                                    aria-hidden="true"
                                    style={{ left: `${ratio}%` }}
                                    className={cn(
                                        "pointer-events-none absolute top-1 bottom-1 w-[2px] -translate-x-1/2 rounded-full z-10",
                                        simulatedPrediction && activeConflicts.length === 0
                                            ? "bg-cyan-400/75"
                                            : "bg-rose-400"
                                    )}
                                />
                            );
                        })}
                        <input
                            type="range"
                            min={0}
                            max={maxIndex}
                            value={safeIndex}
                            onChange={(e) => onFrameIndexChange(Number(e.target.value))}
                            aria-label={t("timelineAria")}
                            className="w-full accent-cyan-400 cursor-pointer relative z-20"
                        />
                    </div>

                    <span className="font-mono text-xs font-bold text-slate-200 w-14 text-right tabular-nums shrink-0">
                        T+{currentOffset}s
                    </span>
                </div>

                {displayedConflicts.length > 0 && (
                    <div className="flex flex-wrap items-center gap-1.5 pt-0.5">
                        {displayedConflicts.slice(0, 3).map((c, idx) => {
                            const isSelected = Boolean(c.id && selectedConflict?.id === c.id);
                            const isClearedInPreview =
                                Boolean(simulatedPrediction) && activeConflicts.length === 0;
                            const primaryDot =
                                resolveFlightColor(flightColorMap, c.primary?.id)?.base ??
                                "#22d3ee";
                            const secondaryDot =
                                resolveFlightColor(flightColorMap, c.secondary?.id)?.base ??
                                "#c084fc";
                            return (
                                <button
                                    key={c.id ?? idx}
                                    type="button"
                                    onClick={() => onSelectConflict(c)}
                                    className={cn(
                                        "w-full sm:w-auto flex-1 inline-flex items-center justify-between gap-2 px-2.5 py-1.5 rounded-[4px] border text-[11px] font-mono transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-cyan-400",
                                        isClearedInPreview
                                            ? "bg-cyan-950/30 border-cyan-500/35 text-cyan-200"
                                            : isSelected
                                              ? "bg-rose-500/15 border-rose-500/45 text-rose-100"
                                              : "bg-slate-900/90 border-slate-800 hover:border-rose-500/35 text-slate-200"
                                    )}
                                >
                                    <span className="inline-flex items-center gap-1.5 min-w-0 truncate font-semibold">
                                        <span
                                            aria-hidden="true"
                                            className="w-2 h-2 rounded-full shrink-0"
                                            style={{ backgroundColor: primaryDot }}
                                        />
                                        <span className="truncate">
                                            {c.primary?.label || "UAV"}
                                        </span>
                                        <span
                                            className="text-slate-500 shrink-0"
                                            aria-hidden="true"
                                        >
                                            ×
                                        </span>
                                        <span
                                            aria-hidden="true"
                                            className="w-2 h-2 rounded-full shrink-0"
                                            style={{ backgroundColor: secondaryDot }}
                                        />
                                        <span className="truncate">
                                            {c.secondary?.label || "UAV"}
                                        </span>
                                        <span className="text-slate-300 shrink-0 tabular-nums">
                                            · T+{Math.round(c.timeToConflictSec ?? 0)}s (
                                            {Math.round(c.minSeparationM ?? 0)}m)
                                        </span>
                                    </span>
                                    <span className="inline-flex items-center gap-2 shrink-0">
                                        {autoResolveEnabled &&
                                            typeof c.autoResolveInSec === "number" && (
                                                <span className="px-1 py-0.5 rounded bg-slate-950/90 border border-slate-700/80 text-[9px] text-amber-200 tabular-nums">
                                                    Auto {Math.round(c.autoResolveInSec)}s
                                                </span>
                                            )}
                                        <span className="inline-flex items-center gap-1 text-[10px] text-cyan-300">
                                            <Crosshair className="w-3 h-3" aria-hidden="true" />
                                            <span>{t("focusCpaHint")}</span>
                                        </span>
                                    </span>
                                </button>
                            );
                        })}
                    </div>
                )}

                {liveConflicts.length === 0 && !simulatedPrediction && lastAutoResolution ? (
                    <div
                        role="status"
                        className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-[4px] bg-cyan-950/35 border border-cyan-500/35 text-cyan-200 text-[11px] font-mono font-semibold self-start"
                    >
                        <CheckCircle2
                            className="w-3.5 h-3.5 shrink-0 text-cyan-300"
                            aria-hidden="true"
                        />
                        <span>
                            {t("autoResolvedBanner", {
                                label: lastAutoResolution.label || lastAutoResolution.kind || "",
                                flight: lastAutoResolution.targetFlightLabel || "UAV",
                            })}
                        </span>
                    </div>
                ) : (
                    isResolved &&
                    activeConflicts.length === 0 &&
                    !simulatedPrediction && (
                        <div
                            role="status"
                            className="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-[4px] bg-emerald-950/35 border border-emerald-500/35 text-emerald-200 text-[11px] font-mono font-semibold self-start"
                        >
                            <CheckCircle2
                                className="w-3.5 h-3.5 shrink-0 text-emerald-400"
                                aria-hidden="true"
                            />
                            <span>{t("resolvedBanner")}</span>
                        </div>
                    )
                )}

                <div className="flex flex-wrap items-center gap-x-3 gap-y-1 pt-1 border-t border-slate-800/75 text-[10px] font-mono text-slate-400">
                    <span className="inline-flex items-center gap-1.5">
                        <span className="w-3.5 h-[3px] rounded-full bg-cyan-300" />
                        <span>{t("legendFlown")}</span>
                    </span>
                    <span className="inline-flex items-center gap-1.5">
                        <span className="w-4 border-t-2 border-dashed border-cyan-400" />
                        <span>{t("legendForecast")}</span>
                    </span>
                    <span className="inline-flex items-center gap-1.5">
                        <span className="w-4 border-t-2 border-dashed border-rose-400" />
                        <span>{t("legendCpa")}</span>
                    </span>
                    <span className="inline-flex items-center gap-1.5">
                        <span className="w-3.5 h-[3px] rounded-full bg-emerald-400" />
                        <span>{t("legendPreview")}</span>
                    </span>
                </div>
            </ChamferCard>
        </div>
    );
}
