"use client";

import { useTranslations } from "next-intl";
import { Lightbulb, TrendingUp, TrendingDown } from "lucide-react";
import { PageHeader, CustomSelect, ErrorState, KpiStrip, ChamferCard } from "@/components/ui";
import { EmergencyNavTabs } from "@/components/emergency/EmergencyNavTabs";
import {
    useEmergencyTrendsAnalytics,
    type IntervalKey,
    type TimeRangeKey,
} from "./useEmergencyTrendsAnalytics";
import { IncidentSeverityTimelineCard } from "./IncidentSeverityTimelineCard";
import { IncidentCategoryBreakdownCard } from "./IncidentCategoryBreakdownCard";
import { TopAircraftIncidentsCard } from "./TopAircraftIncidentsCard";

export function EmergencyTrendsView() {
    const t = useTranslations("emergency");
    const {
        timeRange,
        setTimeRange,
        interval,
        setInterval,
        timeRangeOptions,
        intervalOptions,
        getTypeLabel,
        trends,
        droneMap,
        sortedTypes,
        sortedDrones,
        insights,
        maxTrendTotal,
        totalByType,
        loading,
        kpiItems,
        statsError,
        trendsError,
        refetchStats,
        refetchTrends,
    } = useEmergencyTrendsAnalytics();

    return (
        <div className="p-4 sm:p-6 lg:p-8 flex flex-col gap-5 w-full">
            <PageHeader title={t("title")}>
                <div className="w-36">
                    <CustomSelect
                        id="trend-time-range"
                        ariaLabel={t("trends.timeRangeAria")}
                        value={timeRange}
                        onValueChange={(v) => setTimeRange(v as TimeRangeKey)}
                        options={timeRangeOptions}
                    />
                </div>

                <div className="w-32">
                    <CustomSelect
                        id="trend-interval"
                        ariaLabel={t("trends.intervalAria")}
                        value={interval}
                        onValueChange={(v) => setInterval(v as IntervalKey)}
                        options={intervalOptions}
                    />
                </div>
            </PageHeader>

            <EmergencyNavTabs />

            {statsError && trendsError ? (
                <ErrorState
                    title={t("trends.loadErrorTitle")}
                    description={t("trends.loadErrorDesc")}
                    onRetry={() => {
                        refetchStats();
                        refetchTrends();
                    }}
                />
            ) : (
                <>
                    <KpiStrip items={kpiItems} loading={loading} columns={6} />

                    {insights.length > 0 && (
                        <ChamferCard size="md" className="w-full">
                            <div className="px-4 py-2.5 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-2">
                                <h2 className="text-xs font-mono font-bold uppercase tracking-wider text-slate-900">
                                    {t("trends.insightsHeading")}
                                </h2>
                                <span className="text-[11px] font-mono text-[var(--color-text-muted)] tabular-nums">
                                    {insights.length}
                                </span>
                            </div>
                            <ul className="divide-y divide-[var(--color-border-subtle)]">
                                {insights.map((insight, idx) => {
                                    const Icon =
                                        insight.tone === "warning"
                                            ? TrendingUp
                                            : insight.tone === "success"
                                              ? TrendingDown
                                              : Lightbulb;
                                    const iconTone =
                                        insight.tone === "warning"
                                            ? "text-[var(--color-status-connecting-text)]"
                                            : insight.tone === "success"
                                              ? "text-[var(--color-status-online-text)]"
                                              : "text-[var(--color-accent)]";
                                    return (
                                        <li
                                            key={idx}
                                            className="px-4 py-2.5 flex items-start gap-2.5 text-xs text-slate-800"
                                        >
                                            <Icon
                                                className={`w-4 h-4 shrink-0 mt-0.5 ${iconTone}`}
                                                aria-hidden="true"
                                            />
                                            <span className="leading-relaxed">
                                                {insight.message}
                                            </span>
                                        </li>
                                    );
                                })}
                            </ul>
                        </ChamferCard>
                    )}

                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-5 w-full">
                        <IncidentSeverityTimelineCard
                            trends={trends}
                            interval={interval}
                            maxTrendTotal={maxTrendTotal}
                        />

                        <IncidentCategoryBreakdownCard
                            sortedTypes={sortedTypes}
                            totalByType={totalByType}
                            getTypeLabel={getTypeLabel}
                        />
                    </div>

                    <TopAircraftIncidentsCard sortedDrones={sortedDrones} droneMap={droneMap} />
                </>
            )}
        </div>
    );
}
