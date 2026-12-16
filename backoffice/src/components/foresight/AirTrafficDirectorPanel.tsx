"use client";

import { memo, useEffect, useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { useMutation } from "@tanstack/react-query";
import { X, Loader2, AlertTriangle, Eye, RefreshCw } from "lucide-react";
import { ChamferCard, StatusBadge, Switch, Tooltip } from "@/components/ui";
import { isSeraRuleKey } from "@/types";
import {
    advise,
    applyResolution,
    simulateResolution,
} from "@/generated/safety/api/4d-foresight-deconfliction/4d-foresight-deconfliction";
import { useAppLocale } from "@/i18n";
import { cn } from "@/lib";
import { formatLocalizedMessage } from "@/utils";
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
        remainingSec < 10 ? "bg-rose-400" : remainingSec <= 15 ? "bg-amber-400" : "bg-slate-300";

    return (
        <div className="border-b border-slate-700/80 bg-[#0F172A]/40 shrink-0">
            <div className="px-3.5 py-1.5 flex items-center justify-between gap-2">
                <span
                    className={cn(
                        "truncate text-[10px] font-mono font-semibold tabular-nums",
                        remainingSec < 10
                            ? "text-rose-300"
                            : remainingSec <= 15
                              ? "text-amber-300"
                              : "text-slate-200"
                    )}
                >
                    {remainingSec === 0
                        ? t("autoExecuting")
                        : t("autoCountdown", { sec: remainingSec })}
                </span>
            </div>
            <div className="w-full h-[2px] bg-slate-700/80 overflow-hidden">
                <div
                    className={cn("h-full transition-all duration-500", barColorClass)}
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

export const AirTrafficDirectorPanel = memo(function AirTrafficDirectorPanel({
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
    const tConflicts = useTranslations("conflicts");
    const tCommon = useTranslations("common");
    const locale = useAppLocale();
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
        mutationFn: () => advise({ conflict }),
        meta: { defaultErrorMessage: t("director.adviseFailed") },
    });

    const simulateMutation = useMutation({
        mutationFn: ({ option }: { option: ForesightResolutionOption; idx: number }) =>
            simulateResolution({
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
            applyResolution({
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

    const buildOptionSummary = (
        opt: ForesightResolutionOption,
        defaultGiveWayId?: string | null
    ) => {
        const parts: string[] = [];
        if (opt.objectId && (!defaultGiveWayId || opt.objectId !== defaultGiveWayId)) {
            parts.push(resolveTargetLabel(opt.objectId));
        }
        const estSepM = extractEstimatedSepM(opt);
        const kind = (opt.kind || "").toLowerCase();
        if (kind === "hold" && opt.delaySec != null && opt.delaySec > 0) {
            parts.push(t("director.specDelay", { sec: Math.round(opt.delaySec) }));
        } else if (estSepM === null) {
            if (kind === "altitude" && opt.altitudeDeltaM != null) {
                parts.push(
                    t("director.specVert", {
                        sign: opt.altitudeDeltaM > 0 ? "+" : "",
                        delta: Math.round(opt.altitudeDeltaM),
                    })
                );
            } else if (
                kind === "lateral" &&
                opt.lateralOffsetM != null &&
                opt.lateralOffsetM !== 0
            ) {
                parts.push(
                    t("director.specLateral", { dist: Math.round(Math.abs(opt.lateralOffsetM)) })
                );
            } else if (kind === "speed" && opt.targetSpeedMps != null && opt.targetSpeedMps > 0) {
                parts.push(t("director.specSpeed", { speed: Math.round(opt.targetSpeedMps) }));
            }
        }
        if (estSepM !== null) {
            parts.push(t("director.sepSummary", { sep: estSepM }));
        }
        return parts.join(" · ");
    };

    const orderedOptions = useMemo(
        () =>
            (advice?.options ?? [])
                .map((option, originalIndex) => ({ option, originalIndex }))
                .sort((a, b) => {
                    const aRec = advice?.recommendedIndex === a.originalIndex ? 0 : 1;
                    const bRec = advice?.recommendedIndex === b.originalIndex ? 0 : 1;
                    return aRec - bRec || a.originalIndex - b.originalIndex;
                }),
        [advice?.options, advice?.recommendedIndex]
    );
    const highlightedOriginalIdx =
        activePreviewIndex !== null ? activePreviewIndex : advice?.recommendedIndex;

    return (
        <div className="absolute top-14 right-3 bottom-3 z-30 flex flex-col justify-start pointer-events-none max-w-[calc(100%-1.5rem)]">
            <ChamferCard
                size="sm"
                className="pointer-events-auto w-[348px] max-w-full max-h-full bg-slate-500/80 p-[1px] drop-shadow-[0_12px_24px_rgba(15,23,42,0.38)]"
                innerClassName="bg-[#1E293B]/96 text-slate-100 overflow-hidden"
            >
                <div className="px-3.5 py-2 border-b border-slate-700/80 flex flex-col gap-1 shrink-0">
                    <div className="flex items-center justify-between gap-2">
                        <div className="flex items-center gap-2 min-w-0">
                            <span
                                aria-hidden="true"
                                className={cn(
                                    "w-2 h-2 rounded-full shrink-0",
                                    isPreviewClear ? "bg-emerald-400" : "bg-rose-400"
                                )}
                            />
                            <span className="text-[11px] font-sans font-bold uppercase tracking-wider text-slate-200 truncate">
                                {t("director.title")}
                            </span>
                        </div>

                        <div className="flex items-center gap-2 shrink-0">
                            {onToggleAutoResolve && (
                                <div className="inline-flex items-center gap-1.5">
                                    <span className="text-[11px] font-sans text-slate-300 select-none">
                                        {t("autoShort")}
                                    </span>
                                    <Switch
                                        checked={autoResolveEnabled}
                                        disabled={isUpdatingAutoResolve}
                                        onCheckedChange={() => onToggleAutoResolve()}
                                        aria-label={t("autoToggleAria")}
                                        className="data-[state=checked]:bg-[#475569] data-[state=checked]:hover:bg-[#64748B]"
                                        trackClassName="group-data-[state=checked]:bg-[#334155]"
                                    />
                                </div>
                            )}
                            <button
                                type="button"
                                onClick={onClose}
                                aria-label={t("director.closeAria")}
                                className="w-7 h-7 rounded-[4px] text-slate-300 hover:text-white hover:bg-[#334155] inline-flex items-center justify-center transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-300"
                            >
                                <X className="w-4 h-4" aria-hidden="true" />
                            </button>
                        </div>
                    </div>

                    <button
                        type="button"
                        onClick={onFocusCpa}
                        title={t("director.focusCpaTitle")}
                        className="flex items-center gap-1.5 text-left font-mono text-[13px] font-bold text-white hover:text-slate-100 transition-colors cursor-pointer min-w-0 truncate focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-300 rounded-[3px]"
                    >
                        <span className="truncate">{primaryLabel}</span>
                        <span className="text-slate-300 shrink-0" aria-hidden="true">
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

                <div className="px-3.5 py-1.5 border-b border-slate-700/80 bg-[#0F172A]/40 flex items-center justify-between gap-2 text-[11px] font-mono tabular-nums shrink-0">
                    <span className="font-bold text-white">T+{cpaTimeSec}s</span>
                    <span className="text-slate-500" aria-hidden="true">
                        ·
                    </span>
                    <Tooltip content={t("director.minBufferSub")} side="top">
                        <span className="inline-flex items-center gap-1 cursor-help min-w-0 truncate">
                            <span className="font-sans text-[10px] text-slate-300">
                                {t("director.metricHorizSep")}
                            </span>
                            <span className="font-bold text-rose-300">{minSepM}m</span>
                        </span>
                    </Tooltip>
                    <span className="text-slate-500" aria-hidden="true">
                        ·
                    </span>
                    <span className="inline-flex items-center gap-1 shrink-0">
                        <span className="font-sans text-[10px] text-slate-300">
                            {t("director.metricAltitude")}
                        </span>
                        <span className="font-bold text-white">{cpaAltM}m</span>
                    </span>
                </div>

                {simulatedPrediction && activePreviewIndex !== null && (
                    <div
                        className={cn(
                            "px-3.5 py-1.5 border-b flex items-center justify-between gap-2 text-[11px] font-mono shrink-0",
                            isPreviewClear
                                ? "bg-emerald-950/60 border-emerald-500/40 text-emerald-200"
                                : "bg-[#0F172A]/75 border-slate-600/80 text-slate-200"
                        )}
                    >
                        <span className="inline-flex items-center gap-1.5 min-w-0 truncate font-semibold">
                            <Eye
                                className={cn(
                                    "w-3.5 h-3.5 shrink-0",
                                    isPreviewClear ? "text-emerald-300" : "text-slate-200"
                                )}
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
                            className="text-[10px] font-sans font-semibold text-slate-200 hover:text-white underline underline-offset-2 shrink-0 cursor-pointer"
                        >
                            {t("director.exitPreviewShort")}
                        </button>
                    </div>
                )}

                <div className="overflow-y-auto utm-scroll-dark flex flex-col text-xs min-h-0">
                    {adviseMutation.isPending ? (
                        <div
                            role="status"
                            aria-busy="true"
                            aria-label={t("director.computingAria")}
                            className="divide-y divide-slate-700/75"
                        >
                            {Array.from({ length: 3 }).map((_, idx) => (
                                <div key={idx} className="px-3.5 py-3 flex flex-col gap-2">
                                    <div className="h-3.5 w-40 rounded bg-slate-700/80 animate-pulse motion-reduce:animate-none" />
                                    <div className="h-3 w-full rounded bg-slate-700/50 animate-pulse motion-reduce:animate-none" />
                                </div>
                            ))}
                            <span className="sr-only">{t("director.computingAria")}</span>
                        </div>
                    ) : advice ? (
                        <>
                            {(advice.encounterGeometry ||
                                advice.giveWayFlightId ||
                                advice.rightOfWayRule) &&
                                (() => {
                                    const normalizedGeom = advice.encounterGeometry?.toLowerCase();
                                    const showGeomBadge = Boolean(
                                        normalizedGeom &&
                                        normalizedGeom !== "unknown" &&
                                        normalizedGeom !== "airspace_or_single"
                                    );
                                    const rowRule = advice.rightOfWayRule;
                                    return (
                                        <div className="px-3.5 py-2 border-b border-slate-700/75 bg-[#0F172A]/25 flex flex-col gap-0.5">
                                            {(showGeomBadge || advice.giveWayFlightId) && (
                                                <div className="flex flex-wrap items-center gap-x-2.5 gap-y-1 text-[11px] font-sans text-slate-300">
                                                    {showGeomBadge && normalizedGeom && (
                                                        <StatusBadge
                                                            status={normalizedGeom}
                                                            tone="dark"
                                                        />
                                                    )}
                                                    {advice.giveWayFlightId && (
                                                        <span>
                                                            <span className="text-slate-300">
                                                                {t("director.giveWayLabel")}:{" "}
                                                            </span>
                                                            <span className="font-mono font-semibold text-white">
                                                                {resolveTargetLabel(
                                                                    advice.giveWayFlightId
                                                                )}
                                                            </span>
                                                        </span>
                                                    )}
                                                </div>
                                            )}
                                            {rowRule && (
                                                <p className="text-[11px] font-sans text-slate-300 leading-snug">
                                                    {isSeraRuleKey(rowRule)
                                                        ? tConflicts(`seraRules.${rowRule}`)
                                                        : rowRule}
                                                </p>
                                            )}
                                        </div>
                                    );
                                })()}
                            <div className="px-3.5 pt-2 pb-1 text-[10px] font-sans font-semibold uppercase tracking-wider text-slate-300">
                                {t("director.rankedOptions")}
                            </div>

                            <div className="divide-y divide-slate-700/75">
                                {orderedOptions.map(({ option: opt, originalIndex }) => {
                                    const isRecommended = advice.recommendedIndex === originalIndex;
                                    const isThisPreviewing = previewingIndex === originalIndex;
                                    const isThisApplying = applyingIndex === originalIndex;
                                    const isActivePreview =
                                        Boolean(simulatedPrediction) &&
                                        activePreviewIndex === originalIndex;
                                    const isPrimaryRow = originalIndex === highlightedOriginalIdx;
                                    const summaryLine = buildOptionSummary(
                                        opt,
                                        advice.giveWayFlightId
                                    );
                                    const optTitle =
                                        formatLocalizedMessage(opt.labelMessage, locale, {
                                            fallbackText: opt.label,
                                        }) ||
                                        opt.kind ||
                                        t("director.optionFallback", {
                                            index: originalIndex + 1,
                                        });

                                    return (
                                        <div
                                            key={originalIndex}
                                            className={cn(
                                                "px-3.5 py-2.5 border-l-2 flex flex-col gap-1.5 transition-colors",
                                                isActivePreview
                                                    ? isPreviewClear
                                                        ? "border-l-emerald-400 bg-[#334155]/45"
                                                        : "border-l-sky-300 bg-[#334155]/45"
                                                    : isRecommended && activePreviewIndex === null
                                                      ? "border-l-slate-200 bg-[#334155]/35"
                                                      : "border-l-transparent hover:bg-[#334155]/25"
                                            )}
                                        >
                                            <div className="flex items-baseline justify-between gap-2 min-w-0">
                                                <span
                                                    title={optTitle}
                                                    className="font-sans text-xs font-semibold text-white leading-snug truncate"
                                                >
                                                    {optTitle}
                                                </span>
                                                {isRecommended && (
                                                    <span className="text-[10px] font-sans font-semibold text-slate-200 shrink-0">
                                                        {t("director.recBadge")}
                                                    </span>
                                                )}
                                            </div>

                                            <div className="flex items-center justify-between gap-2 min-w-0">
                                                {summaryLine ? (
                                                    <p
                                                        title={summaryLine}
                                                        className="font-sans text-[11px] text-slate-300 truncate leading-normal min-w-0 flex-1 tabular-nums"
                                                    >
                                                        {summaryLine}
                                                    </p>
                                                ) : (
                                                    <span className="flex-1" />
                                                )}

                                                <div className="flex items-center gap-1.5 shrink-0">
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
                                                            "h-7 px-2.5 rounded-[4px] border text-[11px] font-sans font-semibold inline-flex items-center justify-center gap-1.5 transition-colors cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-300",
                                                            isActivePreview
                                                                ? "border-slate-300 bg-[#334155] text-white"
                                                                : "border-slate-500/80 bg-transparent hover:bg-[#334155] text-slate-200 hover:text-white"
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
                                                            "h-7 px-2.5 rounded-[4px] border text-[11px] font-sans font-semibold inline-flex items-center justify-center gap-1.5 transition-colors cursor-pointer disabled:opacity-50 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-300",
                                                            isPrimaryRow
                                                                ? "border-transparent bg-slate-100 hover:bg-white text-slate-900"
                                                                : "border-slate-500/70 bg-[#334155] hover:bg-[#475569] text-slate-100"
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
                                        </div>
                                    );
                                })}
                            </div>
                        </>
                    ) : (
                        <div className="px-3.5 py-3 flex flex-col items-start gap-2 text-slate-300">
                            <span>{t("director.emptyError")}</span>
                            <button
                                type="button"
                                onClick={() => adviseMutation.mutate()}
                                className="inline-flex items-center gap-1 px-2.5 py-1 rounded-[4px] border border-slate-500/80 bg-[#334155] hover:bg-[#475569] text-slate-100 font-sans text-[11px] font-semibold cursor-pointer"
                            >
                                <RefreshCw className="w-3 h-3" aria-hidden="true" />
                                <span>{tCommon("retry")}</span>
                            </button>
                        </div>
                    )}

                    {statusNote && (
                        <div className="p-3 border-t border-slate-700/80">
                            <div
                                role="status"
                                className="rounded-[4px] bg-[#0F172A]/70 border border-rose-400/45 px-2.5 py-1.5 text-[11px] text-rose-200 flex items-center gap-1.5"
                            >
                                <AlertTriangle
                                    className="w-3.5 h-3.5 shrink-0 text-rose-300"
                                    aria-hidden="true"
                                />
                                <span>{statusNote}</span>
                            </div>
                        </div>
                    )}
                </div>
            </ChamferCard>
        </div>
    );
});
