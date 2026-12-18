import { useEffect, useState } from "react";
import { useTranslations } from "next-intl";
import { Eye, X } from "lucide-react";
import { Switch, Tooltip } from "@/components/ui";
import { cn } from "@/lib";
import type { ForesightPredictedConflict, ForesightPrediction } from "@/types";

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
        if (!enabled || typeof initialSec !== "number" || initialSec <= 0) return;
        const timer = setInterval(() => {
            setElapsedSec((prev) => Math.min(initialSec, prev + 1));
        }, 1000);
        return () => clearInterval(timer);
    }, [enabled, initialSec]);

    const remainingSec =
        typeof initialSec === "number" ? Math.max(0, initialSec - elapsedSec) : null;
    if (!enabled || remainingSec === null) return null;

    const totalSec = Math.max(initialSec ?? 1, 1);
    const progressPct = Math.min(100, Math.max(0, (remainingSec / totalSec) * 100));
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

interface AutoAtcControlsProps {
    conflict: ForesightPredictedConflict;
    primaryLabel: string;
    secondaryLabel: string;
    autoResolveEnabled: boolean;
    isUpdatingAutoResolve: boolean;
    onToggleAutoResolve?: () => void;
    simulatedPrediction: ForesightPrediction | null;
    activePreviewIndex: number | null;
    isPreviewClear: boolean;
    previewRemainingCount: number;
    onClearPreview: () => void;
    onFocusCpa: () => void;
    onClose: () => void;
}

export function AutoAtcControls({
    conflict,
    primaryLabel,
    secondaryLabel,
    autoResolveEnabled,
    isUpdatingAutoResolve,
    onToggleAutoResolve,
    simulatedPrediction,
    activePreviewIndex,
    isPreviewClear,
    previewRemainingCount,
    onClearPreview,
    onFocusCpa,
    onClose,
}: AutoAtcControlsProps) {
    const t = useTranslations("foresight");
    const cpaTimeSec = Math.round(conflict.timeToConflictSec ?? 0);
    const minSepM = Math.round(conflict.minSeparationM ?? 0);
    const cpaAltM = Math.round(conflict.altitudeM ?? 100);

    return (
        <>
            <div className="px-3.5 py-2 border-b border-slate-700/80 flex flex-col gap-1 shrink-0">
                <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2 min-w-0">
                        <span
                            aria-hidden="true"
                            className={cn(
                                "w-1.5 h-1.5 rounded-full shrink-0",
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
                            className="min-h-11 min-w-11 lg:min-h-0 lg:min-w-0 lg:w-7 lg:h-7 chamfer-xs text-slate-300 hover:text-white hover:bg-[#334155] inline-flex items-center justify-center transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-slate-300"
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
                                ? t("director.previewSafeBanner", { index: activePreviewIndex + 1 })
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
        </>
    );
}
