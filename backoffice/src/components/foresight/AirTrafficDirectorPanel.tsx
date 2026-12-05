"use client";

import { useEffect, useState } from "react";
import { useTranslations } from "next-intl";
import { useMutation } from "@tanstack/react-query";
import { X, Loader2, AlertTriangle, Eye, RefreshCw } from "lucide-react";
import { ChamferCard, Switch, Tooltip } from "@/components/ui";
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
}: {
    initialSec?: number | null;
    enabled: boolean;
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

    if (!enabled || remainingSec === null) {
        return null;
    }

    const progressPct = Math.min(100, Math.max(0, (remainingSec / 70) * 100));
    const barColorClass =
        remainingSec < 10 ? "bg-rose-400" : remainingSec <= 15 ? "bg-amber-400" : "bg-cyan-400";

    return (
        <div className="px-3.5 py-2 border-b border-slate-800/90 bg-slate-900/60 flex flex-col gap-1.5 shrink-0">
            <span
                className={cn(
                    "truncate text-[10px] font-mono font-semibold tabular-nums",
                    remainingSec < 10
                        ? "text-rose-300"
                        : remainingSec <= 15
                          ? "text-amber-300"
                          : "text-cyan-200"
                )}
            >
                {remainingSec === 0
                    ? t("autoExecuting")
                    : t("autoCountdown", { sec: remainingSec })}
            </span>
            <div className="w-full h-1 rounded-full bg-slate-800 overflow-hidden">
                <div
                    className={cn("h-full transition-all duration-500 rounded-full", barColorClass)}
                    style={{ width: `${progressPct}%` }}
                />
            </div>
        </div>
    );
}

function extractEstimatedSepM(opt: ForesightResolutionOption): number | null {
    if (opt.rationale) {
        const approxMatch = opt.rationale.match(/~\s*(\d+)\s*m\b/i);
        if (approxMatch) {
            return Number(approxMatch[1]);
        }
        const sepMatch = opt.rationale.match(
            /(?:giãn cách|clearance|separation)[^\d]{0,24}(\d+)\s*m\b/i
        );
        if (sepMatch) {
            return Number(sepMatch[1]);
        }
    }
    if ((opt.kind || "").toLowerCase() === "altitude" && typeof opt.altitudeDeltaM === "number") {
        return Math.round(Math.abs(opt.altitudeDeltaM));
    }
    return null;
}

export function AirTrafficDirectorPanel({
    conflict,
    horizonSec,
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
                        targetSpeedMps: option.targetSpeedMps,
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
                    targetSpeedMps: option.targetSpeedMps,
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

    const buildOptionSummary = (opt: ForesightResolutionOption, targetFlightLabel: string) => {
        const parts: string[] = [targetFlightLabel];
        const kind = (opt.kind || "").toLowerCase();
        if (kind === "hold" && opt.delaySec != null && opt.delaySec > 0) {
            parts.push(t("director.specDelay", { sec: Math.round(opt.delaySec) }));
        } else if (kind === "altitude") {
            parts.push(t("director.zeroDelay"));
        } else if (kind === "lateral" && opt.lateralOffsetM != null && opt.lateralOffsetM !== 0) {
            parts.push(
                t("director.specLateral", { dist: Math.round(Math.abs(opt.lateralOffsetM)) })
            );
        } else if (kind === "speed" && opt.targetSpeedMps != null && opt.targetSpeedMps > 0) {
            parts.push(t("director.specSpeed", { speed: Math.round(opt.targetSpeedMps) }));
        }
        const estSepM = extractEstimatedSepM(opt);
        if (estSepM !== null) {
            parts.push(t("director.sepSummary", { sep: estSepM }));
        }
        return parts.join(" • ");
    };

    const orderedOptions = (advice?.options ?? [])
        .map((option, originalIndex) => ({ option, originalIndex }))
        .sort((a, b) => {
            const aRec = advice?.recommendedIndex === a.originalIndex ? 0 : 1;
            const bRec = advice?.recommendedIndex === b.originalIndex ? 0 : 1;
            return aRec - bRec || a.originalIndex - b.originalIndex;
        });
    const highlightedOriginalIdx =
        activePreviewIndex !== null ? activePreviewIndex : advice?.recommendedIndex;

    return (
        <div className="absolute top-14 right-3 bottom-3 z-30 flex flex-col justify-start pointer-events-none max-w-[calc(100%-1.5rem)]">
            <ChamferCard
                size="sm"
                className="pointer-events-auto w-[364px] max-w-full max-h-full bg-slate-700/80 p-[1px] drop-shadow-[0_14px_28px_rgba(2,6,23,0.48)]"
                innerClassName="bg-slate-950/92 backdrop-blur-md text-slate-100 overflow-hidden"
            >
                <div className="px-3.5 py-3 border-b border-slate-800/90 flex flex-col gap-2 shrink-0">
                    <div className="flex items-center justify-between gap-2">
                        <div className="flex items-center gap-2 min-w-0">
                            <span
                                aria-hidden="true"
                                className={cn(
                                    "w-2 h-2 rounded-full shrink-0",
                                    isPreviewClear ? "bg-cyan-400" : "bg-rose-500"
                                )}
                            />
                            <span className="text-xs font-mono font-bold uppercase tracking-wider text-slate-100 truncate">
                                {t("director.title")}
                            </span>
                        </div>

                        <div className="flex items-center gap-2 shrink-0">
                            {onToggleAutoResolve && (
                                <div className="inline-flex items-center gap-1.5">
                                    <span className="text-[11px] text-slate-400 select-none">
                                        {t("autoShort")}
                                    </span>
                                    <Switch
                                        checked={autoResolveEnabled}
                                        disabled={isUpdatingAutoResolve}
                                        onCheckedChange={() => onToggleAutoResolve()}
                                        aria-label={t("autoToggleAria")}
                                        className="data-[state=checked]:bg-[#3c68b3] data-[state=checked]:hover:bg-[#4f7fd1]"
                                        trackClassName="group-data-[state=checked]:bg-[#2B508F]"
                                    />
                                </div>
                            )}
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

                    <button
                        type="button"
                        onClick={onFocusCpa}
                        title={t("director.focusCpaTitle")}
                        className="flex items-center gap-1.5 text-left font-mono text-xs font-bold text-slate-100 hover:text-white transition-colors cursor-pointer min-w-0 truncate focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-400 rounded-[3px]"
                    >
                        <span className="truncate">{primaryLabel}</span>
                        <span className="text-slate-500 shrink-0" aria-hidden="true">
                            ↔
                        </span>
                        <span className="truncate">{secondaryLabel}</span>
                    </button>
                </div>

                <AutoResolveCountdownBar
                    key={`${conflict.id ?? "cpa"}:${conflict.autoResolveInSec ?? "none"}`}
                    initialSec={conflict.autoResolveInSec}
                    enabled={autoResolveEnabled}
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

                <div className="p-3.5 overflow-y-auto utm-scroll-dark flex flex-col gap-3 text-xs min-h-0">
                    <div className="rounded-md border border-slate-800/90 bg-slate-900/55 px-3 py-2.5 grid grid-cols-3 divide-x divide-slate-800/90 shrink-0">
                        <div className="pr-2 flex flex-col gap-1 min-w-0">
                            <span className="text-[10px] font-mono uppercase tracking-wider text-slate-400 truncate">
                                {t("director.metricCpaTime")}
                            </span>
                            <span className="text-sm font-mono font-bold text-white tabular-nums">
                                T+{cpaTimeSec}s
                            </span>
                        </div>
                        <Tooltip content={t("director.minBufferSub")} side="top">
                            <div className="px-2.5 flex flex-col gap-1 min-w-0 cursor-help">
                                <span className="text-[10px] font-mono uppercase tracking-wider text-slate-400 truncate">
                                    {t("director.metricHorizSep")}
                                </span>
                                <span className="text-sm font-mono font-bold text-rose-400 tabular-nums">
                                    {minSepM}m
                                </span>
                            </div>
                        </Tooltip>
                        <div className="pl-2.5 flex flex-col gap-1 min-w-0">
                            <span className="text-[10px] font-mono uppercase tracking-wider text-slate-400 truncate">
                                {t("director.metricAltitude")}
                            </span>
                            <span className="text-sm font-mono font-bold text-white tabular-nums">
                                {cpaAltM}m
                            </span>
                        </div>
                    </div>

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
                                    className="rounded-md border border-slate-800 bg-slate-900/60 p-3 flex flex-col gap-2"
                                >
                                    <div className="h-3.5 w-40 rounded bg-slate-800 animate-pulse" />
                                    <div className="h-3 w-full rounded bg-slate-800/70 animate-pulse" />
                                    <div className="grid grid-cols-2 gap-2 pt-0.5">
                                        <div className="h-8 rounded bg-slate-800/70 animate-pulse" />
                                        <div className="h-8 rounded bg-slate-800/70 animate-pulse" />
                                    </div>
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
                                {orderedOptions.map(({ option: opt, originalIndex }) => {
                                    const isRecommended = advice.recommendedIndex === originalIndex;
                                    const isThisPreviewing = previewingIndex === originalIndex;
                                    const isThisApplying = applyingIndex === originalIndex;
                                    const isActivePreview =
                                        Boolean(simulatedPrediction) &&
                                        activePreviewIndex === originalIndex;
                                    const isHighlighted = originalIndex === highlightedOriginalIdx;
                                    const targetFlightLabel = resolveTargetLabel(opt.objectId);
                                    const summaryLine = buildOptionSummary(opt, targetFlightLabel);

                                    return (
                                        <div
                                            key={originalIndex}
                                            className={cn(
                                                "rounded-md border p-3 flex flex-col gap-2 transition-colors",
                                                isActivePreview
                                                    ? "border-[#2B508F] bg-slate-900/85"
                                                    : isRecommended
                                                      ? "border-[#2B508F] bg-slate-900/70"
                                                      : "border-slate-800/90 bg-slate-900/45 hover:border-slate-700/80"
                                            )}
                                        >
                                            <div className="flex items-center justify-between gap-2 min-w-0">
                                                <span className="font-mono text-xs font-bold text-slate-100 leading-snug truncate">
                                                    {opt.label ||
                                                        opt.kind ||
                                                        t("director.optionFallback", {
                                                            index: originalIndex + 1,
                                                        })}
                                                </span>
                                                {isRecommended && (
                                                    <span className="px-2 py-0.5 rounded-[4px] border border-[#2B508F] text-slate-100 text-[10px] font-mono font-bold tracking-wider shrink-0 leading-none">
                                                        {t("director.recBadge")}
                                                    </span>
                                                )}
                                            </div>

                                            <p
                                                title={summaryLine}
                                                className="font-mono text-[10px] text-slate-400 truncate leading-normal"
                                            >
                                                {summaryLine}
                                            </p>

                                            <div className="grid grid-cols-2 gap-2 pt-0.5">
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
                                                                idx: originalIndex,
                                                            });
                                                        }
                                                    }}
                                                    className={cn(
                                                        "h-8 rounded-[5px] border text-[11px] font-semibold inline-flex items-center justify-center gap-1.5 transition-colors cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-400",
                                                        isActivePreview
                                                            ? "border-[#2B508F] bg-[#2B508F]/20 text-white"
                                                            : "border-slate-700/90 bg-transparent hover:bg-slate-800/80 text-slate-200"
                                                    )}
                                                >
                                                    {isThisPreviewing && (
                                                        <Loader2
                                                            className="w-3 h-3 animate-spin"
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
                                                        applyMutation.mutate({
                                                            option: opt,
                                                            idx: originalIndex,
                                                        })
                                                    }
                                                    className={cn(
                                                        "h-8 rounded-[5px] border text-[11px] font-semibold inline-flex items-center justify-center gap-1.5 transition-colors cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-400",
                                                        isHighlighted
                                                            ? "border-[#2B508F] bg-[#2B508F] hover:bg-[#3560ab] text-white"
                                                            : "border-slate-700/90 bg-transparent hover:bg-slate-800/80 text-slate-200"
                                                    )}
                                                >
                                                    {isThisApplying && (
                                                        <Loader2
                                                            className="w-3 h-3 animate-spin"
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
