"use client";

import { useTranslations } from "next-intl";
import { Play, Pause, RotateCcw, Loader2, X } from "lucide-react";
import { ChamferCard, Tooltip } from "@/components/ui";
import { cn } from "@/lib";
import {
    SCHEDULED_MANEUVER_STATUS,
    type ForesightPrediction,
    type ForesightPredictedConflict,
    type ForesightAutoResolutionEvent,
    type ForesightScheduledManeuver,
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
    onRunDemo: () => void;
    onResetDemo: () => void;
    isRunningDemo?: boolean;
    isResettingDemo?: boolean;
    isResolved?: boolean;
    hasOpenDirector?: boolean;
    lastAutoResolution?: ForesightAutoResolutionEvent | null;
    scheduledManeuvers?: ForesightScheduledManeuver[];
    selectedConflict: ForesightPredictedConflict | null;
    onSelectConflict: (conflict: ForesightPredictedConflict | null) => void;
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
    onRunDemo,
    onResetDemo,
    isRunningDemo = false,
    isResettingDemo = false,
    isResolved = false,
    hasOpenDirector = false,
    lastAutoResolution,
    scheduledManeuvers,
    selectedConflict,
    onSelectConflict,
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
    const hasTrackedUavs = (activeData?.objects ?? []).some((obj) => obj.kind !== "manned");
    const demoBusy = isRunningDemo || isResettingDemo;

    const hasArmedManeuver =
        !simulatedPrediction &&
        Boolean(scheduledManeuvers?.some((m) => m.status === SCHEDULED_MANEUVER_STATUS.ARMED));
    const statusDotClass =
        loading || isRunningDemo
            ? "bg-sky-300"
            : activeConflicts.length > 0
              ? "bg-rose-400"
              : simulatedPrediction
                ? "bg-emerald-400"
                : hasArmedManeuver
                  ? "bg-amber-400"
                  : liveConflicts.length === 0 &&
                      (isResolved ||
                          Boolean(lastAutoResolution) ||
                          Boolean(scheduledManeuvers?.length))
                    ? "bg-emerald-400"
                    : "bg-slate-400";

    const playLabel = !hasTrackedUavs
        ? t("runDemo")
        : isPlaying
          ? t("pauseTimeline")
          : t("playTimeline");

    return (
        <div
            className={cn(
                "absolute bottom-3 left-3 z-30 pointer-events-none max-w-[calc(100%-1.5rem)]",
                hasOpenDirector ? "w-[420px] lg:max-w-[calc(100%-22.5rem)]" : "w-[420px]"
            )}
        >
            <ChamferCard
                size="sm"
                className="pointer-events-auto w-full bg-slate-500/80 p-[1px] drop-shadow-[0_12px_24px_rgba(15,23,42,0.36)]"
                innerClassName="bg-[#1E293B]/96 px-3.5 py-2.5 text-slate-100 flex flex-col gap-2"
            >
                <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2 min-w-0">
                        <span
                            aria-hidden="true"
                            className={cn("w-2 h-2 rounded-full shrink-0", statusDotClass)}
                        />
                        <span className="text-xs font-sans font-bold uppercase tracking-wide text-slate-100 truncate">
                            {t("title")}
                        </span>
                    </div>

                    <div className="flex items-center gap-1.5 shrink-0">
                        <div className="h-7 flex items-center gap-0.5 text-[11px] font-mono">
                            {[180, 300, 600].map((h) => (
                                <button
                                    key={h}
                                    type="button"
                                    aria-pressed={horizonSec === h}
                                    onClick={() => onHorizonChange(h)}
                                    className={cn(
                                        "h-full px-2 rounded-[4px] transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-300",
                                        horizonSec === h
                                            ? "bg-[#334155] text-white font-semibold"
                                            : "text-slate-300 hover:text-white hover:bg-[#334155]/50"
                                    )}
                                >
                                    {t("horizonMin", { min: h / 60 })}
                                </button>
                            ))}
                        </div>

                        <button
                            type="button"
                            onClick={onRunDemo}
                            disabled={demoBusy}
                            className="h-7 px-2.5 inline-flex items-center gap-1 chamfer-xs bg-[#334155] hover:bg-[#475569] text-[11px] font-sans font-semibold text-white transition-colors cursor-pointer disabled:opacity-60 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-inset focus-visible:ring-slate-200 shrink-0"
                        >
                            {isRunningDemo ? (
                                <Loader2 className="w-3 h-3 animate-spin" aria-hidden="true" />
                            ) : (
                                <Play className="w-3 h-3 text-slate-200" aria-hidden="true" />
                            )}
                            <span>{t("runDemo")}</span>
                        </button>

                        <Tooltip content={t("resetDemo")} side="top">
                            <button
                                type="button"
                                onClick={onResetDemo}
                                disabled={demoBusy}
                                aria-label={t("resetDemo")}
                                className="w-7 h-7 rounded-[4px] text-slate-300 hover:text-white hover:bg-[#334155] inline-flex items-center justify-center transition-colors cursor-pointer disabled:opacity-55 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-300"
                            >
                                {isResettingDemo ? (
                                    <Loader2
                                        className="w-3.5 h-3.5 animate-spin"
                                        aria-hidden="true"
                                    />
                                ) : (
                                    <RotateCcw className="w-3.5 h-3.5" aria-hidden="true" />
                                )}
                            </button>
                        </Tooltip>

                        <button
                            type="button"
                            onClick={onClose}
                            title={t("closeForesight")}
                            aria-label={t("closeForesight")}
                            className="w-7 h-7 rounded-[4px] text-slate-300 hover:text-white hover:bg-[#334155] inline-flex items-center justify-center transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-300"
                        >
                            <X className="w-3.5 h-3.5" aria-hidden="true" />
                        </button>
                    </div>
                </div>

                <div className="flex items-center gap-2.5">
                    <Tooltip content={playLabel} side="top">
                        <button
                            type="button"
                            onClick={() => {
                                if (!hasTrackedUavs) {
                                    onRunDemo();
                                } else {
                                    onTogglePlay();
                                }
                            }}
                            disabled={demoBusy || (hasTrackedUavs && maxIndex === 0)}
                            aria-label={playLabel}
                            className="w-8 h-8 rounded-[4px] bg-[#334155]/75 hover:bg-[#475569] border border-slate-500/75 flex items-center justify-center text-slate-100 shrink-0 cursor-pointer disabled:opacity-40 focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-300"
                        >
                            {isRunningDemo ? (
                                <Loader2 className="w-3.5 h-3.5 animate-spin" aria-hidden="true" />
                            ) : isPlaying && hasTrackedUavs ? (
                                <Pause className="w-3.5 h-3.5" aria-hidden="true" />
                            ) : (
                                <Play className="w-3.5 h-3.5" aria-hidden="true" />
                            )}
                        </button>
                    </Tooltip>

                    <div className="relative flex-1 flex items-center h-6">
                        <input
                            type="range"
                            min={0}
                            max={maxIndex}
                            value={safeIndex}
                            onChange={(e) => onFrameIndexChange(Number(e.target.value))}
                            aria-label={t("timelineAria")}
                            className="w-full accent-slate-200 cursor-pointer relative z-10"
                        />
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
                            const sepM = Math.round(c.minSeparationM ?? 0);
                            const cpaSec = Math.round(c.timeToConflictSec ?? 0);
                            const isClearedInPreview =
                                Boolean(simulatedPrediction) && activeConflicts.length === 0;
                            const isSelected = Boolean(c.id && selectedConflict?.id === c.id);
                            const tooltipLabel = t("cpaMarkerTooltip", { sep: sepM });

                            return (
                                <Tooltip key={c.id ?? idx} content={tooltipLabel} side="top">
                                    <button
                                        type="button"
                                        style={{ left: `${ratio}%` }}
                                        onMouseDown={(e) => e.stopPropagation()}
                                        onClick={(e) => {
                                            e.stopPropagation();
                                            onSelectConflict(c);
                                        }}
                                        aria-label={`${tooltipLabel} (T+${cpaSec}s)`}
                                        className={cn(
                                            "absolute top-1/2 -translate-x-1/2 -translate-y-1/2 z-20 w-3 h-3 rounded-full transition-transform hover:scale-125 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-rose-300",
                                            isClearedInPreview
                                                ? "bg-emerald-400 ring-2 ring-emerald-300/40"
                                                : isSelected
                                                  ? "bg-rose-400 ring-4 ring-rose-400/35"
                                                  : "bg-rose-500 ring-4 ring-rose-500/20"
                                        )}
                                    />
                                </Tooltip>
                            );
                        })}
                    </div>

                    <span className="font-mono text-xs font-bold text-slate-200 w-14 text-right tabular-nums shrink-0">
                        T+{currentOffset}s
                    </span>
                </div>

                {!simulatedPrediction && scheduledManeuvers && scheduledManeuvers.length > 0 && (
                    <div
                        className="flex flex-wrap items-center gap-1.5 pt-1.5 border-t border-slate-700/80"
                        data-testid="foresight-scheduled-maneuvers"
                    >
                        {scheduledManeuvers.map((item, idx) => {
                            const isArmed = item.status === SCHEDULED_MANEUVER_STATUS.ARMED;
                            const flight = item.objectLabel ?? item.objectId ?? "UAV";
                            const targetAlt = Math.round(item.targetAltitudeM ?? 0);
                            const cruiseAlt = Math.round(item.returnCruiseAltM ?? targetAlt);
                            const sec = Math.max(0, Math.round(item.activatesInSec ?? 0));
                            const targetSpeed = Math.round(item.targetSpeedMps ?? 0);
                            const cruiseSpeed = Math.round(
                                item.returnCruiseSpeedMps ?? targetSpeed
                            );

                            let detail: string;
                            if (isArmed) {
                                detail = t("scheduled.armedDetail", {
                                    flight,
                                    cruise: cruiseAlt,
                                    target: targetAlt,
                                    sec,
                                });
                            } else if ((item.kind ?? "").toLowerCase() === "speed") {
                                detail = t("scheduled.executingSpeedDetail", {
                                    flight,
                                    speed: targetSpeed,
                                    cruise: cruiseSpeed,
                                });
                            } else {
                                detail = t("scheduled.executingAltDetail", {
                                    flight,
                                    target: targetAlt,
                                    cruise: cruiseAlt,
                                });
                            }

                            return (
                                <div
                                    key={`${item.objectId ?? flight}-${idx}`}
                                    className={cn(
                                        "inline-flex items-center gap-1.5 px-2 py-1 rounded-[4px] border text-[11px] font-mono tabular-nums max-w-full",
                                        isArmed
                                            ? "bg-amber-950/55 border-amber-500/45 text-amber-100"
                                            : "bg-sky-950/55 border-sky-500/45 text-sky-100"
                                    )}
                                >
                                    <span
                                        className={cn(
                                            "w-1.5 h-1.5 rounded-full shrink-0",
                                            isArmed ? "bg-amber-400" : "bg-emerald-400"
                                        )}
                                        aria-hidden="true"
                                    />
                                    <span className="font-bold tracking-wider uppercase shrink-0">
                                        {isArmed
                                            ? t("scheduled.armedBadge")
                                            : t("scheduled.executingBadge")}
                                    </span>
                                    <span className="text-slate-200 truncate">{detail}</span>
                                </div>
                            );
                        })}
                    </div>
                )}
            </ChamferCard>
        </div>
    );
}
