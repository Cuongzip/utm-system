"use client";

import { useEffect, useState } from "react";
import { useTranslations } from "next-intl";
import { useMutation } from "@tanstack/react-query";
import {
    X,
    Loader2,
    AlertTriangle,
    Eye,
    RefreshCw,
    Crosshair,
    Pause,
    ArrowUpDown,
    CornerUpRight,
    Check,
} from "lucide-react";
import { ChamferCard } from "@/components/ui";
import { resolveFlightColor, type FlightColorPair } from "@/components/map";
import { intelligenceService } from "@/services";
import { cn } from "@/lib";
import type {
    ForesightPredictedConflict,
    ForesightResolutionOption,
    ForesightPrediction,
} from "@/types";

interface AirTrafficDirectorPanelProps {
    conflict: ForesightPredictedConflict;
    horizonSec: number;
    flightColorMap?: ReadonlyMap<string, FlightColorPair>;
    autoResolveEnabled?: boolean;
    isUpdatingAutoResolve?: boolean;
    onToggleAutoResolve?: () => void;
    simulatedPrediction: ForesightPrediction | null;
    activePreviewIndex: number | null;
    onPreviewSimulated: (
        sim: ForesightPrediction,
        optionIndex: number,
        targetObjectId: string | null
    ) => void;
    onClearPreview: () => void;
    onAppliedResolution: (updated: ForesightPrediction) => void;
    onFocusCpa: () => void;
    onClose: () => void;
}

function AutoResolveCountdownBar({
    initialSec,
    enabled,
    isUpdating,
    onToggle,
}: {
    initialSec?: number | null;
    enabled: boolean;
    isUpdating: boolean;
    onToggle?: () => void;
}) {
    const t = useTranslations("foresight");
    const [elapsedSec, setElapsedSec] = useState(0);

    useEffect(() => {
        if (!enabled || typeof initialSec !== "number" || initialSec <= 0) {
            return;
        }
        const timer = setInterval(() => {
            setElapsedSec((prev) => Math.min(initialSec, prev + 1));
        }, 1000);
        return () => clearInterval(timer);
    }, [enabled, initialSec]);

    const remainingSec =
        typeof initialSec === "number" ? Math.max(0, initialSec - elapsedSec) : null;
    const progressPct =
        remainingSec !== null ? Math.min(100, Math.max(0, (remainingSec / 40) * 100)) : 0;
    const barColorClass =
        remainingSec === null
            ? "bg-slate-600"
            : remainingSec < 10
              ? "bg-rose-400"
              : remainingSec <= 15
                ? "bg-amber-400"
                : "bg-cyan-400";

    return (
        <div className="px-3.5 py-2 border-b border-slate-800/90 bg-slate-900/70 flex flex-col gap-1.5 shrink-0">
            <div className="flex items-center justify-between gap-2 text-[10px] font-mono">
                <span
                    className={cn(
                        "truncate font-semibold tabular-nums",
                        !enabled
                            ? "text-slate-400"
                            : remainingSec !== null && remainingSec < 10
                              ? "text-rose-300"
                              : remainingSec !== null && remainingSec <= 15
                                ? "text-amber-300"
                                : "text-cyan-200"
                    )}
                >
                    {!enabled
                        ? t("autoOff")
                        : remainingSec === 0
                          ? t("autoExecuting")
                          : remainingSec !== null
                            ? t("autoCountdown", { sec: remainingSec })
                            : t("autoOn")}
                </span>
                {onToggle && (
                    <button
                        type="button"
                        disabled={isUpdating}
                        aria-pressed={enabled}
                        aria-label={t("autoToggleAria")}
                        onClick={onToggle}
                        className={cn(
                            "px-1.5 py-0.5 rounded-[3px] border text-[9px] font-mono font-bold tracking-wider transition-colors shrink-0 cursor-pointer disabled:opacity-50",
                            enabled
                                ? "bg-cyan-500/15 border-cyan-400/40 text-cyan-200 hover:bg-cyan-500/25"
                                : "bg-slate-800 border-slate-700 text-slate-300 hover:text-white"
                        )}
                    >
                        {enabled ? t("autoOn") : t("autoOff")}
                    </button>
                )}
            </div>
            {enabled && remainingSec !== null && (
                <div className="w-full h-1 rounded-full bg-slate-800 overflow-hidden">
                    <div
                        className={cn(
                            "h-full transition-all duration-500 rounded-full",
                            barColorClass
                        )}
                        style={{ width: `${progressPct}%` }}
                    />
                </div>
            )}
        </div>
    );
}

function getManeuverIcon(kind?: string) {
    const normalized = (kind || "").toLowerCase();
    if (normalized === "hold") return Pause;
    if (normalized === "lateral") return CornerUpRight;
    return ArrowUpDown;
}

export function AirTrafficDirectorPanel({
    conflict,
    horizonSec,
    flightColorMap,
    autoResolveEnabled = true,
    isUpdatingAutoResolve = false,
    onToggleAutoResolve,
    simulatedPrediction,
    activePreviewIndex,
    onPreviewSimulated,
    onClearPreview,
    onAppliedResolution,
    onFocusCpa,
    onClose,
}: AirTrafficDirectorPanelProps) {
    const t = useTranslations("foresight");
    const tCommon = useTranslations("common");
    const [applyingIndex, setApplyingIndex] = useState<number | null>(null);
    const [previewingIndex, setPreviewingIndex] = useState<number | null>(null);
    const [statusNoteState, setStatusNoteState] = useState<{
        conflictId: string | undefined;
        message: string;
    } | null>(null);
    const statusNote =
        statusNoteState !== null && statusNoteState.conflictId === conflict.id
            ? statusNoteState.message
            : null;

    const adviseMutation = useMutation({
        mutationFn: () => intelligenceService.adviseForesight({ conflict }),
        meta: { defaultErrorMessage: t("director.adviseFailed") },
    });

    const simulateMutation = useMutation({
        mutationFn: ({ option }: { option: ForesightResolutionOption; idx: number }) =>
            intelligenceService.simulateResolution({
                maneuvers: [
                    {
                        objectId: option.objectId ?? conflict.primary?.id,
                        kind: option.kind,
                        delaySec: option.delaySec,
                        altitudeDeltaM: option.altitudeDeltaM,
                        lateralOffsetM: option.lateralOffsetM,
                    },
                ],
                horizon: horizonSec,
                step: 10,
            }),
        meta: { defaultErrorMessage: t("director.simulateFailed") },
        onMutate: ({ idx }) => {
            setPreviewingIndex(idx);
            setStatusNoteState(null);
        },
        onSuccess: (sim, { option, idx }) => {
            onPreviewSimulated(sim, idx, option.objectId ?? conflict.primary?.id ?? null);
        },
        onSettled: () => {
            setPreviewingIndex(null);
        },
    });

    const applyMutation = useMutation({
        mutationFn: ({ option }: { option: ForesightResolutionOption; idx: number }) =>
            intelligenceService.applyForesightResolution({
                maneuver: {
                    objectId: option.objectId ?? conflict.primary?.id,
                    kind: option.kind,
                    delaySec: option.delaySec,
                    altitudeDeltaM: option.altitudeDeltaM,
                    lateralOffsetM: option.lateralOffsetM,
                },
                conflictId: conflict.id,
                horizon: horizonSec,
                step: 10,
            }),
        meta: { defaultErrorMessage: t("director.applyFailed") },
        onMutate: ({ idx }) => {
            setApplyingIndex(idx);
            setStatusNoteState(null);
        },
        onSuccess: (updated) => {
            const remaining = updated.predictedConflicts ?? [];
            onAppliedResolution(updated);
            if (remaining.length > 0) {
                const sep = Math.round(remaining[0]?.minSeparationM ?? 0);
                setStatusNoteState({
                    conflictId: conflict.id,
                    message: t("director.appliedRemainingNote", { sep }),
                });
            }
        },
        onSettled: () => {
            setApplyingIndex(null);
        },
    });

    const adviseTrigger = adviseMutation.mutate;
    useEffect(() => {
        adviseTrigger();
    }, [conflict.id, adviseTrigger]);

    const advice = adviseMutation.data;
    const isMutating = simulateMutation.isPending || applyMutation.isPending;
    const primaryLabel = conflict.primary?.label || "UAV-1";
    const secondaryLabel = conflict.secondary?.label || "UAV-2";
    const primaryColor =
        resolveFlightColor(flightColorMap, conflict.primary?.id)?.base ?? "#22d3ee";
    const secondaryColor =
        resolveFlightColor(flightColorMap, conflict.secondary?.id)?.base ?? "#c084fc";
    const cpaTimeSec = Math.round(conflict.timeToConflictSec ?? 0);
    const minSepM = Math.round(conflict.minSeparationM ?? 0);
    const cpaAltM = Math.round(conflict.altitudeM ?? 100);
    const previewRemainingCount = simulatedPrediction?.predictedConflicts?.length ?? 0;
    const isPreviewClear = Boolean(simulatedPrediction) && previewRemainingCount === 0;

    const resolveTargetLabel = (objectId?: string | null) => {
        if (!objectId) return primaryLabel;
        if (conflict.secondary?.id === objectId) return secondaryLabel;
        if (conflict.primary?.id === objectId) return primaryLabel;
        return objectId.replace(/^(flight:|demo:)/, "").slice(0, 14);
    };

    const resolveSpecBadge = (opt: ForesightResolutionOption) => {
        const kind = (opt.kind || "").toLowerCase();
        if (kind === "hold" && opt.delaySec) {
            return t("director.specDelay", { sec: Math.round(opt.delaySec) });
        }
        if (kind === "altitude" && typeof opt.altitudeDeltaM === "number") {
            const delta = Math.round(opt.altitudeDeltaM);
            return t("director.specVert", {
                sign: delta >= 0 ? "+" : "",
                delta,
            });
        }
        if (kind === "lateral" && opt.lateralOffsetM) {
            return t("director.specLateral", { dist: Math.round(Math.abs(opt.lateralOffsetM)) });
        }
        return null;
    };

    return (
        <div className="absolute top-14 right-3 bottom-3 z-30 flex flex-col justify-start pointer-events-none max-w-[calc(100%-1.5rem)]">
            <ChamferCard
                size="sm"
                className="pointer-events-auto w-[364px] max-w-full max-h-full bg-slate-700/80 p-[1px] drop-shadow-[0_14px_28px_rgba(2,6,23,0.48)]"
                innerClassName="bg-slate-950/92 backdrop-blur-md text-slate-100 overflow-hidden"
            >
                <div className="px-3.5 py-2.5 border-b border-slate-800/90 flex items-center justify-between gap-2 shrink-0">
                    <div className="flex items-center gap-2 min-w-0">
                        <span
                            aria-hidden="true"
                            className={cn(
                                "w-2 h-2 rounded-full shrink-0",
                                isPreviewClear ? "bg-cyan-400" : "bg-rose-500"
                            )}
                        />
                        <span className="text-[11px] font-mono font-bold uppercase tracking-wider text-slate-100 truncate">
                            {t("director.title")}
                        </span>
                        {advice && (
                            <span
                                className={cn(
                                    "px-1.5 py-0.5 rounded-[3px] border text-[9px] font-mono font-bold tracking-wider shrink-0 leading-none",
                                    advice.source === "ai"
                                        ? "bg-cyan-500/15 border-cyan-400/35 text-cyan-200"
                                        : "bg-slate-800/90 border-slate-700 text-slate-300"
                                )}
                            >
                                {advice.source === "ai"
                                    ? t("director.sourceAi")
                                    : t("director.sourcePhysics")}
                            </span>
                        )}
                    </div>
                    <div className="flex items-center gap-1 shrink-0">
                        <button
                            type="button"
                            onClick={onFocusCpa}
                            title={t("director.focusCpaTitle")}
                            aria-label={t("director.focusCpaTitle")}
                            className="w-7 h-7 rounded-[4px] border border-slate-700/80 bg-slate-900/70 text-slate-300 hover:text-cyan-200 hover:border-cyan-500/50 hover:bg-slate-800 inline-flex items-center justify-center transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-cyan-400"
                        >
                            <Crosshair className="w-3.5 h-3.5" aria-hidden="true" />
                        </button>
                        <button
                            type="button"
                            onClick={onClose}
                            aria-label={t("director.closeAria")}
                            className="w-7 h-7 rounded-[4px] text-slate-400 hover:text-white hover:bg-slate-800/80 inline-flex items-center justify-center transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-400"
                        >
                            <X className="w-4 h-4" aria-hidden="true" />
                        </button>
                    </div>
                </div>

                <div className="px-3.5 py-2.5 border-b border-slate-800/90 bg-slate-900/45 flex flex-col gap-2 shrink-0">
                    <div className="flex items-center gap-1.5 flex-wrap">
                        <span className="inline-flex items-center gap-1.5 px-1.5 py-0.5 rounded-[3px] bg-slate-900 border border-slate-700/80 font-mono text-[10px] font-semibold text-slate-100 max-w-[152px]">
                            <span
                                aria-hidden="true"
                                className="w-2 h-2 rounded-full shrink-0"
                                style={{ backgroundColor: primaryColor }}
                            />
                            <span className="truncate">{primaryLabel}</span>
                        </span>
                        <span className="font-mono text-[10px] text-slate-500" aria-hidden="true">
                            ×
                        </span>
                        <span className="inline-flex items-center gap-1.5 px-1.5 py-0.5 rounded-[3px] bg-slate-900 border border-slate-700/80 font-mono text-[10px] font-semibold text-slate-100 max-w-[152px]">
                            <span
                                aria-hidden="true"
                                className="w-2 h-2 rounded-full shrink-0"
                                style={{ backgroundColor: secondaryColor }}
                            />
                            <span className="truncate">{secondaryLabel}</span>
                        </span>
                    </div>

                    {advice?.cause && (
                        <p className="text-[11px] text-slate-400 leading-snug">{advice.cause}</p>
                    )}

                    <div className="grid grid-cols-3 divide-x divide-slate-800/90 pt-2 border-t border-slate-800/80">
                        <div className="pr-2 flex flex-col gap-0.5 min-w-0">
                            <span className="text-[9px] font-mono uppercase tracking-wider text-slate-400 truncate">
                                {t("director.metricCpaTime")}
                            </span>
                            <span className="text-xs font-mono font-bold text-white tabular-nums">
                                T+{cpaTimeSec}s
                            </span>
                        </div>
                        <div className="px-2.5 flex flex-col gap-0.5 min-w-0">
                            <span className="text-[9px] font-mono uppercase tracking-wider text-slate-400 truncate">
                                {t("director.metricHorizSep")}
                            </span>
                            <div className="flex items-baseline gap-1">
                                <span className="text-xs font-mono font-bold text-rose-300 tabular-nums">
                                    {minSepM}m
                                </span>
                                <span className="text-[9px] font-mono text-slate-500 truncate">
                                    {t("director.minBufferSub")}
                                </span>
                            </div>
                        </div>
                        <div className="pl-2.5 flex flex-col gap-0.5 min-w-0">
                            <span className="text-[9px] font-mono uppercase tracking-wider text-slate-400 truncate">
                                {t("director.metricAltitude")}
                            </span>
                            <div className="flex items-baseline gap-1">
                                <span className="text-xs font-mono font-bold text-slate-100 tabular-nums">
                                    {cpaAltM}m
                                </span>
                                <span className="text-[9px] font-mono text-slate-500 truncate">
                                    {t("director.vertBufferSub")}
                                </span>
                            </div>
                        </div>
                    </div>
                </div>

                <AutoResolveCountdownBar
                    key={`${conflict.id ?? "cpa"}:${conflict.autoResolveInSec ?? "none"}`}
                    initialSec={conflict.autoResolveInSec}
                    enabled={autoResolveEnabled}
                    isUpdating={isUpdatingAutoResolve}
                    onToggle={onToggleAutoResolve}
                />

                {simulatedPrediction && activePreviewIndex !== null && (
                    <div
                        className={cn(
                            "px-3.5 py-1.5 border-b flex items-center justify-between gap-2 text-[11px] font-mono shrink-0",
                            isPreviewClear
                                ? "bg-cyan-950/35 border-cyan-500/30 text-cyan-200"
                                : "bg-slate-900/90 border-slate-700 text-slate-200"
                        )}
                    >
                        <span className="inline-flex items-center gap-1.5 min-w-0 truncate font-semibold">
                            <Eye
                                className="w-3.5 h-3.5 text-cyan-300 shrink-0"
                                aria-hidden="true"
                            />
                            <span className="truncate">
                                {isPreviewClear
                                    ? t("director.previewSafeBanner", {
                                          index: activePreviewIndex + 1,
                                      })
                                    : t("director.previewRemainBanner", {
                                          index: activePreviewIndex + 1,
                                          count: previewRemainingCount,
                                      })}
                            </span>
                        </span>
                        <button
                            type="button"
                            onClick={onClearPreview}
                            className="text-[10px] font-mono text-slate-300 hover:text-white underline underline-offset-2 shrink-0 cursor-pointer"
                        >
                            {t("director.exitPreviewShort")}
                        </button>
                    </div>
                )}

                <div className="p-3 overflow-y-auto utm-scroll-dark flex flex-col gap-2.5 text-xs min-h-0">
                    {adviseMutation.isPending ? (
                        <div
                            role="status"
                            aria-busy="true"
                            aria-label={t("director.computingAria")}
                            className="flex flex-col gap-2 py-1"
                        >
                            {Array.from({ length: 3 }).map((_, idx) => (
                                <div
                                    key={idx}
                                    className="rounded-[5px] border border-slate-800 bg-slate-900/60 p-2.5 flex flex-col gap-2"
                                >
                                    <div className="h-3.5 w-36 rounded bg-slate-800 animate-pulse" />
                                    <div className="h-3 w-full rounded bg-slate-800/70 animate-pulse" />
                                    <div className="h-6 w-28 rounded bg-slate-800/70 animate-pulse self-end" />
                                </div>
                            ))}
                            <span className="sr-only">{t("director.computingAria")}</span>
                        </div>
                    ) : advice ? (
                        <>
                            <span className="text-[10px] font-mono font-bold uppercase tracking-wider text-slate-400">
                                {t("director.rankedOptions")}
                            </span>

                            <div className="flex flex-col gap-2">
                                {(advice.options ?? []).map((opt, idx) => {
                                    const isRecommended = advice.recommendedIndex === idx;
                                    const isThisPreviewing = previewingIndex === idx;
                                    const isThisApplying = applyingIndex === idx;
                                    const isActivePreview =
                                        Boolean(simulatedPrediction) && activePreviewIndex === idx;
                                    const ManeuverIcon = getManeuverIcon(opt.kind);
                                    const targetFlightLabel = resolveTargetLabel(opt.objectId);
                                    const targetFlightColor =
                                        resolveFlightColor(
                                            flightColorMap,
                                            opt.objectId ?? conflict.primary?.id
                                        )?.base ?? primaryColor;
                                    const specBadge = resolveSpecBadge(opt);

                                    return (
                                        <div
                                            key={idx}
                                            className={cn(
                                                "rounded-[5px] border p-2.5 flex flex-col gap-1.5 transition-colors",
                                                isActivePreview
                                                    ? "border-cyan-500/55 bg-cyan-950/20"
                                                    : isRecommended
                                                      ? "border-slate-700/90 bg-slate-900/85 border-l-2 border-l-cyan-400"
                                                      : "border-slate-800/90 bg-slate-900/55 hover:border-slate-700/80"
                                            )}
                                        >
                                            <div className="flex items-start justify-between gap-2">
                                                <div className="flex items-center gap-1.5 min-w-0">
                                                    <ManeuverIcon
                                                        className={cn(
                                                            "w-3.5 h-3.5 shrink-0",
                                                            isRecommended || isActivePreview
                                                                ? "text-cyan-300"
                                                                : "text-slate-400"
                                                        )}
                                                        aria-hidden="true"
                                                    />
                                                    <span className="font-mono text-[11px] font-bold text-slate-100 leading-snug">
                                                        {opt.label ||
                                                            opt.kind ||
                                                            t("director.optionFallback", {
                                                                index: idx + 1,
                                                            })}
                                                    </span>
                                                </div>
                                                {isRecommended && (
                                                    <span className="px-1.5 py-0.5 rounded-[3px] bg-cyan-500/12 border border-cyan-400/30 text-[9px] font-mono font-bold tracking-wider text-cyan-300 shrink-0 leading-none">
                                                        {t("director.recBadge")}
                                                    </span>
                                                )}
                                            </div>

                                            <div className="flex items-center gap-1.5 flex-wrap">
                                                <span className="inline-flex items-center gap-1.5 px-1.5 py-0.5 rounded-[3px] bg-slate-950/90 border border-slate-700/80 font-mono text-[10px] font-semibold text-slate-200">
                                                    <span
                                                        aria-hidden="true"
                                                        className="w-1.5 h-1.5 rounded-full shrink-0"
                                                        style={{
                                                            backgroundColor: targetFlightColor,
                                                        }}
                                                    />
                                                    <span>{targetFlightLabel}</span>
                                                </span>
                                                {specBadge && (
                                                    <span className="px-1.5 py-0.5 rounded-[3px] bg-slate-950/75 border border-slate-800 font-mono text-[10px] text-slate-300">
                                                        {specBadge}
                                                    </span>
                                                )}
                                                {opt.sideEffects && (
                                                    <span className="px-1.5 py-0.5 rounded-[3px] bg-slate-950/75 border border-slate-800 font-mono text-[10px] text-slate-400">
                                                        {t("director.tradeOff", {
                                                            text: opt.sideEffects,
                                                        })}
                                                    </span>
                                                )}
                                            </div>

                                            {opt.rationale && (
                                                <p className="text-[11px] text-slate-300/95 leading-snug">
                                                    {opt.rationale}
                                                </p>
                                            )}

                                            <div className="flex items-center justify-end gap-1.5 pt-1">
                                                <button
                                                    type="button"
                                                    disabled={isMutating}
                                                    aria-pressed={isActivePreview}
                                                    onClick={() => {
                                                        if (isActivePreview) {
                                                            onClearPreview();
                                                        } else {
                                                            simulateMutation.mutate({
                                                                option: opt,
                                                                idx,
                                                            });
                                                        }
                                                    }}
                                                    className={cn(
                                                        "h-7 px-2.5 rounded-[4px] border text-[10px] font-mono font-semibold inline-flex items-center gap-1 transition-colors cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-cyan-400",
                                                        isActivePreview
                                                            ? "border-cyan-400/60 bg-cyan-500/20 text-cyan-100"
                                                            : "border-slate-700 bg-slate-800/80 hover:bg-slate-700/80 hover:border-slate-600 text-slate-200"
                                                    )}
                                                >
                                                    {isThisPreviewing ? (
                                                        <Loader2
                                                            className="w-3 h-3 animate-spin"
                                                            aria-hidden="true"
                                                        />
                                                    ) : (
                                                        <Eye
                                                            className="w-3 h-3"
                                                            aria-hidden="true"
                                                        />
                                                    )}
                                                    <span>
                                                        {isActivePreview
                                                            ? t("director.previewActive")
                                                            : t("director.preview4d")}
                                                    </span>
                                                </button>
                                                <button
                                                    type="button"
                                                    disabled={isMutating}
                                                    onClick={() =>
                                                        applyMutation.mutate({ option: opt, idx })
                                                    }
                                                    className="h-7 px-2.5 rounded-[4px] border border-cyan-400/50 bg-cyan-500/20 hover:bg-cyan-500/30 text-[10px] font-mono font-bold text-cyan-50 inline-flex items-center gap-1 transition-colors cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-cyan-300"
                                                >
                                                    {isThisApplying ? (
                                                        <Loader2
                                                            className="w-3 h-3 animate-spin"
                                                            aria-hidden="true"
                                                        />
                                                    ) : (
                                                        <Check
                                                            className="w-3 h-3 text-cyan-300"
                                                            aria-hidden="true"
                                                        />
                                                    )}
                                                    <span>{t("director.confirm")}</span>
                                                </button>
                                            </div>
                                        </div>
                                    );
                                })}
                            </div>
                        </>
                    ) : (
                        <div className="py-3 flex flex-col items-start gap-2 text-slate-400">
                            <span>{t("director.emptyError")}</span>
                            <button
                                type="button"
                                onClick={() => adviseMutation.mutate()}
                                className="inline-flex items-center gap-1 px-2.5 py-1 rounded-[4px] border border-slate-700 bg-slate-800 hover:bg-slate-700 text-slate-200 font-mono text-[11px] font-semibold cursor-pointer"
                            >
                                <RefreshCw className="w-3 h-3" aria-hidden="true" />
                                <span>{tCommon("retry")}</span>
                            </button>
                        </div>
                    )}

                    {statusNote && (
                        <div
                            role="status"
                            className="rounded-[4px] bg-slate-900/90 border border-rose-500/35 px-2.5 py-1.5 text-[11px] text-rose-200 flex items-center gap-1.5"
                        >
                            <AlertTriangle
                                className="w-3.5 h-3.5 shrink-0 text-rose-300"
                                aria-hidden="true"
                            />
                            <span>{statusNote}</span>
                        </div>
                    )}
                </div>
            </ChamferCard>
        </div>
    );
}
