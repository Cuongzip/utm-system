import { useTranslations } from "next-intl";
import { Loader2, RefreshCw } from "lucide-react";
import { StatusBadge } from "@/components/ui";
import { useAppLocale } from "@/i18n";
import { cn } from "@/lib";
import { formatLocalizedMessage } from "@/utils";
import {
    isSeraRuleKey,
    type ForesightAdvice,
    type ForesightPredictedConflict,
    type ForesightPrediction,
    type ForesightResolutionOption,
} from "@/types";

function extractEstimatedSepM(opt: ForesightResolutionOption): number | null {
    if (opt.rationale) {
        const approxMatch = opt.rationale.match(/~\s*(\d+)\s*m\b/i);
        if (approxMatch) return Number(approxMatch[1]);
        const sepMatch = opt.rationale.match(
            /(?:giãn cách|clearance|separation)[^\d]{0,24}(\d+)\s*m\b/i
        );
        if (sepMatch) return Number(sepMatch[1]);
    }
    if ((opt.kind || "").toLowerCase() === "altitude" && typeof opt.altitudeDeltaM === "number") {
        return Math.round(Math.abs(opt.altitudeDeltaM));
    }
    return null;
}

interface DeconflictionAdvisorCardProps {
    conflict: ForesightPredictedConflict;
    primaryLabel: string;
    secondaryLabel: string;
    advice: ForesightAdvice | undefined;
    isAdvisePending: boolean;
    orderedOptions: Array<{ option: ForesightResolutionOption; originalIndex: number }>;
    simulatedPrediction: ForesightPrediction | null;
    activePreviewIndex: number | null;
    isPreviewClear: boolean;
    highlightedOriginalIdx: number | undefined;
    previewingIndex: number | null;
    applyingIndex: number | null;
    isMutating: boolean;
    onRetryAdvise: () => void;
    onClearPreview: () => void;
    onSimulateOption: (option: ForesightResolutionOption, idx: number) => void;
    onApplyOption: (option: ForesightResolutionOption, idx: number) => void;
}

export function DeconflictionAdvisorCard({
    conflict,
    primaryLabel,
    secondaryLabel,
    advice,
    isAdvisePending,
    orderedOptions,
    simulatedPrediction,
    activePreviewIndex,
    isPreviewClear,
    highlightedOriginalIdx,
    previewingIndex,
    applyingIndex,
    isMutating,
    onRetryAdvise,
    onClearPreview,
    onSimulateOption,
    onApplyOption,
}: DeconflictionAdvisorCardProps) {
    const t = useTranslations("foresight");
    const tConflicts = useTranslations("conflicts");
    const tCommon = useTranslations("common");
    const locale = useAppLocale();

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
        if (estSepM !== null) parts.push(t("director.sepSummary", { sep: estSepM }));
        return parts.join(" · ");
    };

    if (isAdvisePending) {
        return (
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
        );
    }

    if (!advice) {
        return (
            <div className="px-3.5 py-3 flex flex-col items-start gap-2 text-slate-300">
                <span>{t("director.emptyError")}</span>
                <button
                    type="button"
                    onClick={onRetryAdvise}
                    className="inline-flex items-center gap-1 px-2.5 py-1 rounded-[4px] border border-slate-500/80 bg-[#334155] hover:bg-[#475569] text-slate-100 font-sans text-[11px] font-semibold cursor-pointer"
                >
                    <RefreshCw className="w-3 h-3" aria-hidden="true" />
                    <span>{tCommon("retry")}</span>
                </button>
            </div>
        );
    }

    const normalizedGeom = advice.encounterGeometry?.toLowerCase();
    const showGeomBadge = Boolean(
        normalizedGeom && normalizedGeom !== "unknown" && normalizedGeom !== "airspace_or_single"
    );

    return (
        <>
            {(advice.encounterGeometry || advice.giveWayFlightId || advice.rightOfWayRule) && (
                <div className="px-3.5 py-2 border-b border-slate-700/75 bg-[#0F172A]/25 flex flex-col gap-0.5">
                    {(showGeomBadge || advice.giveWayFlightId) && (
                        <div className="flex flex-wrap items-center gap-x-2.5 gap-y-1 text-[11px] font-sans text-slate-300">
                            {showGeomBadge && normalizedGeom && (
                                <StatusBadge status={normalizedGeom} tone="dark" />
                            )}
                            {advice.giveWayFlightId && (
                                <span>
                                    <span className="text-slate-300">
                                        {t("director.giveWayLabel")}:{" "}
                                    </span>
                                    <span className="font-mono font-semibold text-white">
                                        {resolveTargetLabel(advice.giveWayFlightId)}
                                    </span>
                                </span>
                            )}
                        </div>
                    )}
                    {advice.rightOfWayRule && (
                        <p className="text-[11px] font-sans text-slate-300 leading-snug">
                            {isSeraRuleKey(advice.rightOfWayRule)
                                ? tConflicts(`seraRules.${advice.rightOfWayRule}`)
                                : advice.rightOfWayRule}
                        </p>
                    )}
                </div>
            )}

            <div className="px-3.5 pt-2 pb-1 text-[10px] font-sans font-semibold uppercase tracking-wider text-slate-300">
                {t("director.rankedOptions")}
            </div>

            <div className="divide-y divide-slate-700/75">
                {orderedOptions.map(({ option: opt, originalIndex }) => {
                    const isRecommended = advice.recommendedIndex === originalIndex;
                    const isThisPreviewing = previewingIndex === originalIndex;
                    const isThisApplying = applyingIndex === originalIndex;
                    const isActivePreview =
                        Boolean(simulatedPrediction) && activePreviewIndex === originalIndex;
                    const isPrimaryRow = originalIndex === highlightedOriginalIdx;
                    const summaryLine = buildOptionSummary(opt, advice.giveWayFlightId);
                    const optTitle =
                        formatLocalizedMessage(opt.labelMessage, locale, {
                            fallbackText: opt.label,
                        }) ||
                        opt.kind ||
                        t("director.optionFallback", { index: originalIndex + 1 });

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
                                        onClick={() =>
                                            isActivePreview
                                                ? onClearPreview()
                                                : onSimulateOption(opt, originalIndex)
                                        }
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
                                        onClick={() => onApplyOption(opt, originalIndex)}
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
    );
}
