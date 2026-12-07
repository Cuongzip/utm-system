"use client";

import { useState, useMemo } from "react";
import { useLocale, useTranslations } from "next-intl";
import { CloudSun } from "lucide-react";
import { ChamferCard, EmptyState, Skeleton, StatusBadge } from "@/components/ui";
import { useHubsWeatherGoNoGo } from "@/hooks";
import type { AppLocale } from "@/i18n";
import { formatLocalizedMessage } from "@/utils";
import { HUB_STATUS, type Hub, type HubGoNoGo } from "@/types";

interface WeatherGoNoGoStripProps {
    hubs: Hub[];
    selectedHubId: string;
    onSelectHub: (hubId: string) => void;
    loadingHubs: boolean;
}

const REDUNDANT_FLIGHT_CATEGORY_RE =
    /^(?:aerodrome\s+flight\s+category\s+is|phân\s+loại\s+điều\s+kiện\s+bay(?:\s+tại)?\s+sân\s+bay)\b/i;

export function WeatherGoNoGoStrip({
    hubs,
    selectedHubId,
    onSelectHub,
    loadingHubs,
}: WeatherGoNoGoStripProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("weather");
    const [showInactive, setShowInactive] = useState(false);

    const { activeHubs, inactiveCount } = useMemo(() => {
        const active = hubs.filter((h) => (h.status || "").toLowerCase() !== HUB_STATUS.INACTIVE);
        return { activeHubs: active, inactiveCount: hubs.length - active.length };
    }, [hubs]);

    const visibleHubs = useMemo(() => {
        if (showInactive || activeHubs.length === 0) return hubs;
        const selectedInInactive = hubs.find(
            (h) => h.id === selectedHubId && (h.status || "").toLowerCase() === HUB_STATUS.INACTIVE
        );
        return selectedInInactive ? [...activeHubs, selectedInInactive] : activeHubs;
    }, [hubs, activeHubs, showInactive, selectedHubId]);

    const results = useHubsWeatherGoNoGo(visibleHubs);

    if (loadingHubs) {
        return (
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 gap-2.5">
                {Array.from({ length: 6 }).map((_, idx) => (
                    <ChamferCard key={idx} size="sm">
                        <div className="px-3.5 py-2.5 flex flex-col gap-2">
                            <div className="flex items-center justify-between gap-2">
                                <Skeleton className="h-3 w-16" />
                                <Skeleton className="h-4 w-12" />
                            </div>
                            <Skeleton className="h-4 w-36" />
                            <Skeleton className="h-3 w-full" />
                        </div>
                    </ChamferCard>
                ))}
            </div>
        );
    }

    if (hubs.length === 0) {
        return (
            <ChamferCard size="md">
                <EmptyState
                    icon={CloudSun}
                    title={t("matrix.noHubsTitle")}
                    description={t("matrix.noHubsDesc")}
                />
            </ChamferCard>
        );
    }

    return (
        <div className="flex flex-col gap-2">
            <div className="flex items-center justify-between gap-2">
                <h2 className="min-w-0 text-xs font-sans font-bold uppercase tracking-wide text-[var(--color-text-secondary)]">
                    {t("matrix.heading", { count: visibleHubs.length })}
                </h2>
                {inactiveCount > 0 && activeHubs.length > 0 && (
                    <button
                        type="button"
                        onClick={() => setShowInactive((prev) => !prev)}
                        className="min-h-11 lg:min-h-0 lg:h-8 whitespace-nowrap shrink-0 inline-flex items-center text-xs font-sans font-semibold text-[var(--color-text-secondary)] hover:text-[var(--color-text-primary)] chamfer-border-xs [--chamfer-bg:var(--color-surface-panel)] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)] px-3"
                    >
                        {showInactive
                            ? t("matrix.hideInactive", { count: inactiveCount })
                            : t("matrix.showInactive", { count: inactiveCount })}
                    </button>
                )}
            </div>

            <div className="flex overflow-x-auto snap-x snap-mandatory gap-2.5 pb-1 utm-scroll sm:grid sm:grid-cols-2 lg:grid-cols-3 sm:overflow-visible sm:pb-0">
                {visibleHubs.map((hub, idx) => {
                    const query = results[idx];
                    const data: HubGoNoGo | undefined = query?.data;
                    const isSelected = selectedHubId === hub.id;
                    const verdict = data?.verdict ?? "UNKNOWN";
                    const windMs = data?.windSpeedMs;
                    const visKm =
                        data?.visibilityM != null
                            ? (data.visibilityM / 1000).toFixed(1)
                            : undefined;
                    const alertReason =
                        verdict !== "GO"
                            ? data?.reasonMessages && data.reasonMessages.length > 0
                                ? data.reasonMessages
                                      .filter(
                                          (m) =>
                                              m.code !== "WEATHER_NOGO_FLIGHT_CATEGORY" &&
                                              m.code !== "WEATHER_CAUTION_MVFR"
                                      )
                                      .map((m) => formatLocalizedMessage(m, locale).trim())
                                      .find((text) => text.length > 0)
                                : data?.reasons && data.reasons.length > 0
                                  ? data.reasons
                                        .map((r) => ({
                                            raw: r.trim(),
                                            localized: formatLocalizedMessage(
                                                { defaultMessage: r },
                                                locale
                                            ).trim(),
                                        }))
                                        .find(
                                            ({ raw, localized }) =>
                                                raw.length > 0 &&
                                                !REDUNDANT_FLIGHT_CATEGORY_RE.test(raw) &&
                                                !REDUNDANT_FLIGHT_CATEGORY_RE.test(localized)
                                        )?.localized
                                  : undefined
                            : undefined;

                    return (
                        <ChamferCard
                            key={hub.id}
                            size="sm"
                            className={`min-w-[240px] shrink-0 snap-start sm:min-w-0 transition-colors ${
                                isSelected
                                    ? "!bg-[var(--color-accent)]"
                                    : "hover:!bg-[var(--color-border-control)]"
                            }`}
                            innerClassName={
                                isSelected ? "bg-[var(--color-accent-tint)]" : undefined
                            }
                        >
                            <button
                                type="button"
                                aria-pressed={isSelected}
                                onClick={() => onSelectHub(hub.id)}
                                className="w-full text-left px-3.5 py-2.5 flex flex-col gap-1.5 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                            >
                                <div className="flex items-center justify-between gap-2 w-full">
                                    <span className="text-[10px] font-mono font-bold uppercase tracking-wider text-[var(--color-text-muted)] truncate">
                                        {hub.code}
                                    </span>
                                    {query?.isLoading ? (
                                        <Skeleton className="h-4 w-12 shrink-0" />
                                    ) : query?.isError ? (
                                        <StatusBadge status="offline" label="N/A" />
                                    ) : (
                                        <StatusBadge status={verdict} />
                                    )}
                                </div>

                                <div
                                    className="text-xs font-bold text-slate-900 truncate w-full"
                                    title={hub.name}
                                >
                                    {hub.name}
                                </div>

                                <div className="pt-1.5 border-t border-slate-200/80 flex items-center justify-between gap-1.5 text-[11px] font-mono text-slate-600 tabular-nums w-full">
                                    <span>{windMs != null ? `${windMs.toFixed(1)}m/s` : "--"}</span>
                                    <span className="text-slate-300" aria-hidden="true">
                                        ·
                                    </span>
                                    <span>{visKm != null ? `${visKm}km` : "--"}</span>
                                    <span className="text-slate-300" aria-hidden="true">
                                        ·
                                    </span>
                                    {data?.lowestCloudCeilingFtAgl != null && (
                                        <>
                                            <span>
                                                {Math.round(data.lowestCloudCeilingFtAgl)}ft
                                            </span>
                                            <span className="text-slate-300" aria-hidden="true">
                                                ·
                                            </span>
                                        </>
                                    )}
                                    <span className="font-bold text-slate-800">
                                        {data?.flightCategory || "--"}
                                    </span>
                                </div>

                                {data?.convectiveActivity && (
                                    <div className="pt-0.5">
                                        <StatusBadge status="convective" />
                                    </div>
                                )}

                                {alertReason && (
                                    <div
                                        className="text-[10px] text-[var(--color-text-muted)] font-medium truncate w-full"
                                        title={alertReason}
                                    >
                                        {alertReason}
                                    </div>
                                )}
                            </button>
                        </ChamferCard>
                    );
                })}
            </div>
        </div>
    );
}
