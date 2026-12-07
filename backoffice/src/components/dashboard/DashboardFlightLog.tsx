"use client";

import { memo, useMemo } from "react";
import { useTranslations } from "next-intl";
import Link from "next/link";
import { ChamferCard, StatusBadge, EmptyState, Skeleton } from "@/components/ui";
import { cn } from "@/lib";
import { compareCreatedDesc, formatDateTime } from "@/utils";
import {
    ACTIVE_FLIGHT_STATUSES,
    DEFAULT_FLIGHT_STATUS,
    type Flight,
    type FlightStatus,
    type Hub,
} from "@/types";

interface DashboardFlightLogProps {
    flights: Flight[];
    hubs?: Hub[];
    isLoading: boolean;
    className?: string;
}

export const DashboardFlightLog = memo(function DashboardFlightLog({
    flights = [],
    hubs = [],
    isLoading = false,
    className,
}: DashboardFlightLogProps) {
    const t = useTranslations("dashboard");
    const tc = useTranslations("common");

    const hubCodeMap = useMemo(() => {
        const map = new Map<string, string>();
        for (const h of hubs) {
            if (h.id) {
                map.set(h.id, h.code || h.name || "HUB");
            }
        }
        return map;
    }, [hubs]);

    const recentFlights = useMemo(() => {
        return [...flights].sort(compareCreatedDesc).slice(0, 6);
    }, [flights]);

    const countLabel =
        !isLoading && flights.length > 0
            ? t("ofTotalFlights", {
                  shown: recentFlights.length,
                  total: flights.length,
              }).replace(/^·\s*/, "")
            : null;

    return (
        <ChamferCard size="md" className={cn("w-full", className)}>
            <div className="h-11 px-4 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-3 shrink-0">
                <div className="flex items-center gap-2 min-w-0">
                    <h2 className="text-xs font-sans font-bold text-[var(--color-text-primary)] uppercase tracking-wide truncate">
                        {t("recentFlights")}
                    </h2>
                    {countLabel && (
                        <span className="px-1.5 py-0.5 rounded bg-[var(--color-surface-card)] text-[11px] font-mono tabular-nums text-[var(--color-text-secondary)] shrink-0">
                            {countLabel}
                        </span>
                    )}
                </div>
                <Link
                    href="/dashboard/flights"
                    className="inline-flex items-center min-h-11 lg:min-h-0 px-2 lg:px-1 text-xs font-sans font-semibold text-[var(--color-accent-hover)] hover:underline transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded shrink-0"
                >
                    <span>{tc("viewAll")}</span>
                </Link>
            </div>

            {isLoading ? (
                <div className="divide-y divide-[var(--color-border-subtle)] flex-1">
                    {Array.from({ length: 4 }).map((_, i) => (
                        <div key={i} className="px-4 py-3 flex items-center justify-between gap-3">
                            <div className="flex flex-col gap-1.5">
                                <Skeleton className="h-3.5 w-28" />
                                <Skeleton className="h-3 w-36" />
                            </div>
                            <Skeleton className="h-5 w-16" />
                        </div>
                    ))}
                </div>
            ) : recentFlights.length === 0 ? (
                <EmptyState
                    compact
                    title={t("noRecentFlights")}
                    description={t("noRecentFlightsDesc")}
                />
            ) : (
                <div className="divide-y divide-[var(--color-border-subtle)] flex-1">
                    {recentFlights.map((flight, idx) => {
                        const flightCode = flight.flightNumber || t("unnumberedFlight");
                        const depLabel = flight.departureHubId
                            ? hubCodeMap.get(flight.departureHubId)
                            : null;
                        const arrLabel = flight.arrivalHubId
                            ? hubCodeMap.get(flight.arrivalHubId)
                            : null;
                        const routeLabel =
                            depLabel && arrLabel ? `${depLabel} → ${arrLabel}` : null;
                        const rawDate =
                            flight.createdOn || flight.actualDeparture || flight.scheduledDeparture;
                        const timeStr = rawDate
                            ? formatDateTime(rawDate, "dd/MM · HH:mm")
                            : tc("unscheduled");
                        const status: FlightStatus = flight.status ?? DEFAULT_FLIGHT_STATUS;

                        const isAirborne = ACTIVE_FLIGHT_STATUSES.includes(status);

                        return (
                            <Link
                                key={flight.id || idx}
                                href={
                                    flight.id
                                        ? isAirborne
                                            ? `/dashboard/flights/${flight.id}/cockpit`
                                            : `/dashboard/flights/${flight.id}`
                                        : "/dashboard/flights"
                                }
                                className="px-4 py-2.5 flex items-center justify-between gap-3 hover:bg-[var(--color-surface-subtle)] transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                            >
                                <div className="min-w-0 flex-1">
                                    <div className="text-xs font-bold font-mono text-[var(--color-text-primary)] truncate">
                                        {flightCode}
                                    </div>
                                    <div className="text-[11px] font-mono text-[var(--color-text-muted)] truncate">
                                        {routeLabel ? (
                                            <>
                                                <span>{routeLabel}</span>
                                                <span className="sm:hidden"> · {timeStr}</span>
                                            </>
                                        ) : (
                                            <span className="sm:hidden">{timeStr}</span>
                                        )}
                                    </div>
                                </div>

                                <div className="flex items-center gap-3 shrink-0">
                                    <span className="hidden sm:inline text-[11px] font-mono tabular-nums text-[var(--color-text-muted)] whitespace-nowrap">
                                        {timeStr}
                                    </span>
                                    <div className="sm:min-w-[88px] flex justify-end">
                                        <StatusBadge status={status} showDot />
                                    </div>
                                </div>
                            </Link>
                        );
                    })}
                </div>
            )}
        </ChamferCard>
    );
});
