"use client";

import { useTranslations } from "next-intl";
import { BarChart3 } from "lucide-react";
import { ChamferCard, EmptyState } from "@/components/ui";
import type { EmergencyTrendVm } from "@/types";
import { formatPeriodLabel, type IntervalKey } from "./useEmergencyTrendsAnalytics";

interface IncidentSeverityTimelineCardProps {
    trends: EmergencyTrendVm[];
    interval: IntervalKey;
    maxTrendTotal: number;
}

export function IncidentSeverityTimelineCard({
    trends,
    interval,
    maxTrendTotal,
}: IncidentSeverityTimelineCardProps) {
    const t = useTranslations("emergency");

    return (
        <ChamferCard size="lg" className="w-full">
            <div className="p-5 flex flex-col gap-4 h-full">
                <div className="flex items-center justify-between gap-2 border-b border-slate-100 pb-2.5">
                    <h2 className="text-xs font-sans font-bold uppercase tracking-wide text-slate-900">
                        {t("trends.overTimeHeading")}
                    </h2>
                    <span className="text-[11px] font-mono text-[var(--color-text-muted)] shrink-0">
                        {trends.length === 1
                            ? t("trends.periodSingle")
                            : t("trends.periodPlural", { count: trends.length })}
                    </span>
                </div>

                {trends.length === 0 ? (
                    <EmptyState
                        as="h3"
                        compact
                        icon={BarChart3}
                        title={t("trends.noTimeSeriesTitle")}
                        description={t("trends.noTimeSeriesDesc")}
                    />
                ) : trends.length === 1 ? (
                    <div className="flex flex-col justify-center gap-3 py-4 flex-1">
                        <div className="flex items-baseline justify-between font-mono">
                            <span className="text-xs text-slate-600">
                                {t("trends.periodLabel")}{" "}
                                <strong className="text-slate-900">
                                    {formatPeriodLabel(trends[0].period, interval)}
                                </strong>
                            </span>
                            <span className="text-xl font-bold text-slate-900 tabular-nums">
                                {t("trends.totalLabel", {
                                    total: Number(trends[0].total ?? 0),
                                })}
                            </span>
                        </div>
                        <div className="grid grid-cols-3 divide-x divide-slate-200 border border-slate-200 rounded-md p-3 text-center font-mono text-xs">
                            <div>
                                <div className="text-sm font-bold text-[var(--color-status-connecting-text)] tabular-nums">
                                    {Number(trends[0].warnings ?? 0)}
                                </div>
                                <div className="text-[10px] uppercase text-[var(--color-text-muted)]">
                                    {t("trends.warning")}
                                </div>
                            </div>
                            <div>
                                <div className="text-sm font-bold text-[var(--color-status-alert-text)] tabular-nums">
                                    {Number(trends[0].critical ?? 0)}
                                </div>
                                <div className="text-[10px] uppercase text-[var(--color-text-muted)]">
                                    {t("trends.critical")}
                                </div>
                            </div>
                            <div>
                                <div className="text-sm font-bold text-[#7F1D1D] tabular-nums">
                                    {Number(trends[0].emergencies ?? 0)}
                                </div>
                                <div className="text-[10px] uppercase text-[var(--color-text-muted)]">
                                    {t("trends.emergency")}
                                </div>
                            </div>
                        </div>
                    </div>
                ) : (
                    <div className="flex flex-col gap-3 flex-1 justify-end">
                        <div className="flex items-stretch gap-2 pt-2">
                            <div
                                aria-hidden="true"
                                className="w-7 shrink-0 h-44 pt-4 flex flex-col justify-between items-end pr-1 text-[10px] font-mono text-[var(--color-text-muted)] tabular-nums select-none"
                            >
                                <span>{maxTrendTotal}</span>
                                <span>{Math.round(maxTrendTotal / 2)}</span>
                                <span>0</span>
                            </div>
                            <div className="relative flex-1 flex items-end gap-1.5 h-44 pt-4">
                                <div
                                    aria-hidden="true"
                                    className="pointer-events-none absolute inset-x-0 top-4 bottom-0 flex flex-col justify-between"
                                >
                                    <div className="w-full border-t border-dashed border-slate-200" />
                                    <div className="w-full border-t border-dashed border-slate-200" />
                                    <div className="w-full border-t border-slate-200" />
                                </div>
                                {trends.map((bucket, idx) => {
                                    const emergencies = Number(bucket.emergencies ?? 0);
                                    const critical = Number(bucket.critical ?? 0);
                                    const warnings = Number(bucket.warnings ?? 0);
                                    const total = Number(bucket.total ?? 0);
                                    const emergencyPx = Math.round(
                                        (emergencies / maxTrendTotal) * 144
                                    );
                                    const criticalPx = Math.round((critical / maxTrendTotal) * 144);
                                    const warningPx = Math.round((warnings / maxTrendTotal) * 144);

                                    return (
                                        <div
                                            key={`${bucket.period ?? idx}-${idx}`}
                                            className="relative z-10 flex-1 flex flex-col items-center justify-end min-w-0 group"
                                            title={t("trends.barTooltip", {
                                                period: bucket.period ?? "",
                                                total,
                                                emergencies,
                                                critical,
                                                warnings,
                                            })}
                                        >
                                            {total > 0 && (
                                                <span className="text-[10px] font-mono text-[var(--color-text-muted)] mb-1 tabular-nums">
                                                    {total}
                                                </span>
                                            )}
                                            <div className="w-full max-w-[32px] flex flex-col justify-end gap-[2px] rounded-t overflow-hidden">
                                                {emergencies > 0 && (
                                                    <div
                                                        className="w-full bg-[#7F1D1D] transition-[height]"
                                                        style={{
                                                            height: `${Math.max(emergencyPx, 4)}px`,
                                                        }}
                                                    />
                                                )}
                                                {critical > 0 && (
                                                    <div
                                                        className="w-full bg-[#DC2626] transition-[height]"
                                                        style={{
                                                            height: `${Math.max(criticalPx, 4)}px`,
                                                        }}
                                                    />
                                                )}
                                                {warnings > 0 && (
                                                    <div
                                                        className="w-full bg-[#D97706] transition-[height]"
                                                        style={{
                                                            height: `${Math.max(warningPx, 4)}px`,
                                                        }}
                                                    />
                                                )}
                                                {total === 0 && (
                                                    <div className="w-full h-[2px] bg-slate-200" />
                                                )}
                                            </div>
                                        </div>
                                    );
                                })}
                            </div>
                        </div>

                        <div className="flex gap-1.5 pl-9 text-[10px] font-mono text-[var(--color-text-muted)] border-t border-slate-100 pt-2">
                            {trends.map((bucket, idx) => (
                                <div
                                    key={`label-${bucket.period ?? idx}-${idx}`}
                                    className="flex-1 text-center truncate tabular-nums"
                                >
                                    {formatPeriodLabel(bucket.period, interval)}
                                </div>
                            ))}
                        </div>

                        <div className="flex items-center justify-center gap-5 pt-1 text-[11px] font-mono text-slate-700">
                            <span className="inline-flex items-center gap-1.5">
                                <span
                                    className="w-2.5 h-2.5 rounded-xs bg-[#D97706]"
                                    aria-hidden="true"
                                />
                                <span>{t("trends.warning")}</span>
                            </span>
                            <span className="inline-flex items-center gap-1.5">
                                <span
                                    className="w-2.5 h-2.5 rounded-xs bg-[#DC2626]"
                                    aria-hidden="true"
                                />
                                <span>{t("trends.critical")}</span>
                            </span>
                            <span className="inline-flex items-center gap-1.5">
                                <span
                                    className="w-2.5 h-2.5 rounded-xs bg-[#7F1D1D]"
                                    aria-hidden="true"
                                />
                                <span>{t("trends.emergency")}</span>
                            </span>
                        </div>
                    </div>
                )}
            </div>
        </ChamferCard>
    );
}
