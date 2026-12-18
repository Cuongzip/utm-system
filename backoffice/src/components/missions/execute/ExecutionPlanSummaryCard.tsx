import { useTranslations } from "next-intl";
import { AlertTriangle } from "lucide-react";
import { Skeleton, StatusBadge } from "@/components/ui";
import { formatDistance } from "@/utils";
import { FEASIBILITY_VERDICT, type MissionExecutionPlan } from "@/types";

interface ExecutionPlanSummaryCardProps {
    plan?: MissionExecutionPlan;
    planLoading: boolean;
    planError: boolean;
    globalSummaryWarnings: string[];
    airspaceAlertLegCount?: number;
}

export function ExecutionPlanSummaryCard({
    plan,
    planLoading,
    planError,
    globalSummaryWarnings,
    airspaceAlertLegCount = 0,
}: ExecutionPlanSummaryCardProps) {
    const t = useTranslations("missions");

    if (planLoading && !plan) {
        return (
            <div
                role="status"
                aria-busy="true"
                aria-label={t("executeModal.calculating")}
                className="pb-4 border-b border-[var(--color-border-subtle)] space-y-3.5"
            >
                <div className="flex items-center justify-between">
                    <Skeleton className="h-3.5 w-36" />
                    <Skeleton className="h-5 w-20" />
                </div>
                <div className="grid grid-cols-3 gap-x-6">
                    {Array.from({ length: 3 }).map((_, idx) => (
                        <div key={idx} className="flex flex-col gap-1.5">
                            <Skeleton className="h-3 w-16" />
                            <Skeleton className="h-5 w-20" />
                        </div>
                    ))}
                </div>
                <span className="sr-only">{t("executeModal.calculating")}</span>
            </div>
        );
    }

    if (planError || !plan) {
        return (
            <div className="pb-3.5 border-b border-[var(--color-border-subtle)] text-xs text-[var(--color-text-secondary)]">
                {t("executeModal.previewUnavailable")}
            </div>
        );
    }

    const durationMinutes = Math.max(1, Math.round(plan.totalDurationSeconds / 60));
    const hasFooterNotes = airspaceAlertLegCount > 0 || globalSummaryWarnings.length > 0;

    return (
        <div className="-mx-4 sm:-mx-6 px-4 sm:px-6 pb-4 border-b border-[var(--color-border-subtle)] space-y-3">
            <div className="flex items-center justify-between gap-2">
                <span className="font-sans text-xs font-bold uppercase tracking-wider text-[var(--color-text-secondary)]">
                    {plan.totalLegs > 1
                        ? t("executeModal.previewHeaderPlural", { count: plan.totalLegs })
                        : t("executeModal.previewHeaderSingle", { count: plan.totalLegs })}
                </span>
                <StatusBadge
                    status={plan.feasible ? FEASIBILITY_VERDICT.GO : FEASIBILITY_VERDICT.MARGINAL}
                    label={
                        plan.feasible
                            ? t("executeModal.feasible")
                            : t("executeModal.reviewRequired")
                    }
                />
            </div>

            <div className="flex items-center justify-between gap-3 py-1">
                <div className="min-w-0">
                    <span className="text-xs font-sans text-[var(--color-text-muted)] block mb-1">
                        {t("executeModal.distance")}
                    </span>
                    <span className="text-[15px] font-bold font-mono tabular-nums text-[var(--color-text-primary)]">
                        {formatDistance(plan.totalDistanceMeters, 2)}
                    </span>
                </div>
                <div
                    className="h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                    aria-hidden="true"
                />
                <div className="min-w-0">
                    <span className="text-xs font-sans text-[var(--color-text-muted)] block mb-1">
                        {t("executeModal.estDuration")}
                    </span>
                    <span className="text-[15px] font-bold font-mono tabular-nums text-[var(--color-text-primary)]">
                        {t("executeModal.minutesShort", { count: durationMinutes })}
                    </span>
                </div>
                <div
                    className="h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                    aria-hidden="true"
                />
                <div className="min-w-0 text-right">
                    <span className="text-xs font-sans text-[var(--color-text-muted)] block mb-1">
                        {t("executeModal.estEnergy")}
                    </span>
                    <span className="text-[15px] font-bold font-mono tabular-nums text-[var(--color-text-primary)]">
                        {Math.round(plan.totalEnergyWh)} Wh
                    </span>
                </div>
            </div>

            {hasFooterNotes && (
                <div className="pt-3 border-t border-[var(--color-border-subtle)] space-y-1.5">
                    {airspaceAlertLegCount > 0 && (
                        <div className="flex items-start gap-2 text-xs text-[var(--color-text-secondary)]">
                            <AlertTriangle
                                className="w-3.5 h-3.5 text-[var(--color-status-connecting-text)] shrink-0 mt-0.5"
                                aria-hidden="true"
                            />
                            <span>
                                {t("executeModal.airspaceAlertLegsSummary", {
                                    flagged: airspaceAlertLegCount,
                                    total: plan.totalLegs,
                                })}
                            </span>
                        </div>
                    )}
                    {globalSummaryWarnings.slice(0, 2).map((warn, idx) => (
                        <div
                            key={idx}
                            className="flex items-start gap-2 text-xs text-[var(--color-text-secondary)]"
                        >
                            <AlertTriangle
                                className="w-3.5 h-3.5 text-[var(--color-status-connecting-text)] shrink-0 mt-0.5"
                                aria-hidden="true"
                            />
                            <span>{warn}</span>
                        </div>
                    ))}
                </div>
            )}
        </div>
    );
}
