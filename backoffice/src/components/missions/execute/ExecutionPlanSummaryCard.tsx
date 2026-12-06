"use client";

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
                className="rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] overflow-hidden"
            >
                <div className="px-3.5 py-2.5 bg-[var(--color-surface-subtle)] border-b border-[var(--color-border-subtle)] flex items-center justify-between">
                    <Skeleton className="h-3.5 w-36" />
                    <Skeleton className="h-5 w-20" />
                </div>
                <div className="px-3.5 py-3 grid grid-cols-3 gap-3">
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
            <div className="p-3 rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-subtle)] text-xs text-[var(--color-text-secondary)]">
                {t("executeModal.previewUnavailable")}
            </div>
        );
    }

    const durationMinutes = Math.max(1, Math.round(plan.totalDurationSeconds / 60));
    const hasFooterNotes = airspaceAlertLegCount > 0 || globalSummaryWarnings.length > 0;

    return (
        <div className="rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] overflow-hidden">
            <div className="px-3.5 py-2.5 bg-[var(--color-surface-subtle)] border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-2">
                <span className="font-sans text-[11px] font-bold uppercase tracking-wider text-[var(--color-text-primary)]">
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

            <div className="px-3.5 py-3 grid grid-cols-3 divide-x divide-[var(--color-border-subtle)]">
                <div className="pr-3">
                    <span className="text-[10px] font-sans font-semibold uppercase tracking-wider text-[var(--color-text-muted)] block mb-0.5">
                        {t("executeModal.distance")}
                    </span>
                    <span className="text-[15px] font-bold font-mono tabular-nums text-[var(--color-text-primary)]">
                        {formatDistance(plan.totalDistanceMeters, 2)}
                    </span>
                </div>
                <div className="px-3">
                    <span className="text-[10px] font-sans font-semibold uppercase tracking-wider text-[var(--color-text-muted)] block mb-0.5">
                        {t("executeModal.estDuration")}
                    </span>
                    <span className="text-[15px] font-bold font-mono tabular-nums text-[var(--color-text-primary)]">
                        {t("executeModal.minutesShort", { count: durationMinutes })}
                    </span>
                </div>
                <div className="pl-3">
                    <span className="text-[10px] font-sans font-semibold uppercase tracking-wider text-[var(--color-text-muted)] block mb-0.5">
                        {t("executeModal.estEnergy")}
                    </span>
                    <span className="text-[15px] font-bold font-mono tabular-nums text-[var(--color-text-primary)]">
                        {Math.round(plan.totalEnergyWh)} Wh
                    </span>
                </div>
            </div>

            {hasFooterNotes && (
                <div className="px-3.5 py-2.5 border-t border-[var(--color-border-subtle)] bg-[var(--color-surface-subtle)]/60 space-y-1">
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
