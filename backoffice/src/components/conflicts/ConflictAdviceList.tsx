import { useLocale, useTranslations } from "next-intl";
import { Check, Compass } from "lucide-react";
import { Skeleton, StatusBadge } from "@/components/ui";
import { formatStatusFallback, type AppLocale } from "@/i18n";
import {
    isSeraRuleKey,
    type Conflict,
    type ConflictResolutionAdvice,
    type ResolutionAdviceOption,
} from "@/types";
import { formatLocalizedMessage } from "@/utils";

const KNOWN_STRATEGY_KEYS = [
    "hover",
    "reroute",
    "divert_altitude",
    "return_to_base",
    "speed_adjustment",
    "altitude_change",
    "hold",
    "auto_cleared",
] as const;

interface ConflictAdviceListProps {
    conflict: Conflict;
    advice: ConflictResolutionAdvice | undefined;
    adviceLoading: boolean;
    adviceOptions: ResolutionAdviceOption[];
    selectedAdviceRank: number | null;
    entityMap: ReadonlyMap<string, string>;
    onSelectOption: (option: ResolutionAdviceOption) => void;
}

export function ConflictAdviceList({
    conflict,
    advice,
    adviceLoading,
    adviceOptions,
    selectedAdviceRank,
    entityMap,
    onSelectOption,
}: ConflictAdviceListProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("conflicts");

    if (!adviceLoading && adviceOptions.length === 0) return null;

    const formatStrategyLabel = (raw?: string) => {
        if (!raw) return "";
        const normalized = raw.toLowerCase();
        if ((KNOWN_STRATEGY_KEYS as readonly string[]).includes(normalized)) {
            return t(`strategies.${normalized as (typeof KNOWN_STRATEGY_KEYS)[number]}`);
        }
        return formatStatusFallback(raw);
    };

    const rawGeometry = advice?.encounterGeometry ?? conflict.encounterGeometry;
    const normalizedGeometry = rawGeometry ? rawGeometry.toLowerCase() : null;
    const showGeometryBadge =
        normalizedGeometry &&
        normalizedGeometry !== "unknown" &&
        normalizedGeometry !== "airspace_or_single";
    const giveWayId = advice?.giveWayFlightId ?? conflict.giveWayFlightId;
    const rowRule = advice?.rightOfWayRule ?? conflict.rightOfWayRule;

    return (
        <div className="space-y-2">
            <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-1.5 font-sans text-[11px] font-bold uppercase tracking-wider text-slate-800">
                    <Compass className="w-3.5 h-3.5 text-slate-600" />
                    <span>{t("modal.advisorTitle")}</span>
                    {advice && (
                        <span
                            className={`px-1.5 py-0.5 rounded text-[10px] font-sans font-bold tracking-wide ${
                                advice.source === "ai"
                                    ? "bg-[var(--color-accent-tint)] text-[var(--color-accent)] border border-[var(--color-border-strong)]"
                                    : "bg-slate-100 text-slate-600 border border-slate-200"
                            }`}
                        >
                            {advice.source === "ai"
                                ? t("modal.sourceAi")
                                : t("modal.sourceGeometry")}
                        </span>
                    )}
                </div>
                <span className="font-sans font-medium text-[10px] text-[var(--color-text-muted)] uppercase">
                    {t("modal.selectManeuver")}
                </span>
            </div>

            {(rawGeometry || giveWayId || rowRule) && (
                <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] font-sans text-slate-600 bg-white border border-slate-200 rounded px-2.5 py-1.5">
                    {showGeometryBadge && <StatusBadge status={normalizedGeometry} />}
                    {giveWayId && (
                        <span>
                            <span className="text-[var(--color-text-muted)]">
                                {t("giveWayLabel")}
                            </span>
                            <span className="font-mono font-semibold text-slate-900">
                                {entityMap.get(giveWayId) || giveWayId.slice(0, 8)}
                            </span>
                        </span>
                    )}
                    {rowRule && (
                        <span>
                            <span className="text-[var(--color-text-muted)]">
                                {t("rowRuleLabel")}
                            </span>
                            <span className="text-slate-700">
                                {isSeraRuleKey(rowRule) ? t(`seraRules.${rowRule}`) : rowRule}
                            </span>
                        </span>
                    )}
                </div>
            )}

            {(advice?.summaryMessage || advice?.summary) && (
                <p className="text-[11px] text-slate-600 leading-snug">
                    {formatLocalizedMessage(advice.summaryMessage, locale, {
                        entityMap,
                        fallbackText: advice.summary,
                    })}
                </p>
            )}

            {adviceLoading ? (
                <div
                    role="status"
                    aria-busy="true"
                    aria-label={t("modal.computingAria")}
                    className="space-y-1.5"
                >
                    {Array.from({ length: 2 }).map((_, idx) => (
                        <div
                            key={idx}
                            className="p-2.5 rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] flex flex-col gap-1.5"
                        >
                            <div className="flex items-center justify-between">
                                <Skeleton className="h-3.5 w-36" />
                                <Skeleton className="h-3 w-20" />
                            </div>
                            <Skeleton className="h-3 w-56" />
                        </div>
                    ))}
                    <span className="sr-only">{t("modal.computingAria")}</span>
                </div>
            ) : (
                <div className="space-y-1.5">
                    {adviceOptions.slice(0, 3).map((opt) => {
                        const isSelected = selectedAdviceRank === opt.rank;
                        const isRecommended = opt.rank === 1;
                        return (
                            <button
                                key={opt.rank}
                                type="button"
                                onClick={() => onSelectOption(opt)}
                                className={`w-full text-left p-2.5 rounded-md border transition-colors cursor-pointer text-xs ${
                                    isSelected
                                        ? "border-[var(--color-border-dark)] bg-[var(--color-surface-card)]"
                                        : "border-[var(--color-border-default)] bg-[var(--color-surface-panel)] hover:border-[var(--color-border-strong)] hover:bg-[var(--color-surface-subtle)]"
                                }`}
                            >
                                <div className="flex items-center justify-between gap-2">
                                    <div className="flex items-center gap-1.5 font-sans font-bold text-slate-900">
                                        {isSelected && (
                                            <Check className="w-3.5 h-3.5 text-slate-900 shrink-0" />
                                        )}
                                        <span>{formatStrategyLabel(opt.strategy)}</span>
                                        {isRecommended && (
                                            <span className="px-1.5 py-0.5 rounded bg-[var(--color-accent)] text-white text-[10px]">
                                                {t("modal.recommended")}
                                            </span>
                                        )}
                                    </div>
                                    <span className="font-mono text-[11px] text-[var(--color-text-muted)] shrink-0 tabular-nums">
                                        {t("modal.sepGain", {
                                            gain: Math.round(opt.expectedSeparationGainM),
                                        })}
                                        {opt.estimatedDelaySeconds > 0
                                            ? ` · +${opt.estimatedDelaySeconds}s`
                                            : ""}
                                    </span>
                                </div>
                                {(opt.rationaleMessage || opt.rationale) && (
                                    <p className="mt-1 text-[11px] text-slate-600 leading-snug">
                                        {formatLocalizedMessage(opt.rationaleMessage, locale, {
                                            entityMap,
                                            fallbackText: opt.rationale,
                                        })}
                                    </p>
                                )}
                            </button>
                        );
                    })}
                </div>
            )}
        </div>
    );
}
