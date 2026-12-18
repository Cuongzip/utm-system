import { useState, useMemo } from "react";
import { useTranslations } from "next-intl";
import { Building2 } from "lucide-react";
import { DataTable, EmptyState, StatusBadge, type DataTableColumn } from "@/components/ui";
import { useHubsAll } from "@/hooks";
import { HUB_STATUS, type HubFleetStatus } from "@/types";
import { HubAircraftSlideOver } from "./HubAircraftSlideOver";

interface FleetHubStatusTabProps {
    hubStatuses: HubFleetStatus[];
    loading: boolean;
}

function resolveHubReadiness(hub: HubFleetStatus) {
    const total = hub.totalDrones ?? 0;
    const available = hub.availableDrones ?? 0;
    const busy = hub.busyDrones ?? 0;
    const charging = hub.chargingDrones ?? 0;
    const maintenance = hub.maintenanceDrones ?? 0;
    const offline = Math.max(0, total - available - busy - charging - maintenance);
    const utilizationPct = Math.min(100, Math.max(0, Math.round(hub.capacityUtilization ?? 0)));
    const readinessStatus =
        available === 0 && total > 0 ? "low_stock" : available > 0 ? "active" : "standby";

    return {
        total,
        available,
        busy,
        charging,
        maintenance,
        offline,
        utilizationPct,
        readinessStatus,
    };
}

export function FleetHubStatusTab({ hubStatuses, loading }: FleetHubStatusTabProps) {
    const t = useTranslations("fleet.hubStatus");
    const [selectedHub, setSelectedHub] = useState<HubFleetStatus | null>(null);
    const { data: allHubs = [] } = useHubsAll();

    const activeHubIds = useMemo(() => {
        const set = new Set<string>();
        for (const h of allHubs) {
            if ((h.status || "").toLowerCase() !== HUB_STATUS.INACTIVE) {
                set.add(h.id);
            }
        }
        return set;
    }, [allHubs]);

    const hubCodeMap = useMemo(() => {
        const map = new Map<string, string>();
        for (const h of allHubs) {
            if (h.id && h.code) {
                map.set(h.id, h.code);
            }
        }
        return map;
    }, [allHubs]);

    const selectedHubCode = selectedHub?.hubId ? hubCodeMap.get(selectedHub.hubId) : undefined;

    const visibleStatuses = useMemo(() => {
        const filtered =
            activeHubIds.size > 0
                ? hubStatuses.filter((hs) => !hs.hubId || activeHubIds.has(hs.hubId))
                : hubStatuses;

        return [...filtered].sort((a, b) => {
            const aLowStock = (a.availableDrones ?? 0) === 0 && (a.totalDrones ?? 0) > 0 ? 0 : 1;
            const bLowStock = (b.availableDrones ?? 0) === 0 && (b.totalDrones ?? 0) > 0 ? 0 : 1;
            if (aLowStock !== bLowStock) return aLowStock - bLowStock;
            const diff = (b.totalDrones ?? 0) - (a.totalDrones ?? 0);
            if (diff !== 0) return diff;
            return (a.hubName || "").localeCompare(b.hubName || "");
        });
    }, [hubStatuses, activeHubIds]);

    const formatBreakdownLine = (meta: ReturnType<typeof resolveHubReadiness>) => {
        const parts: string[] = [];
        if (meta.busy > 0) parts.push(`${meta.busy} ${t("flightShort").toLowerCase()}`);
        if (meta.charging > 0) parts.push(`${meta.charging} ${t("chargeShort").toLowerCase()}`);
        if (meta.maintenance > 0)
            parts.push(`${meta.maintenance} ${t("maintShort").toLowerCase()}`);
        if (meta.offline > 0) parts.push(`${meta.offline} ${t("offlineShort").toLowerCase()}`);
        return parts.join(" · ");
    };

    const columns: DataTableColumn<HubFleetStatus>[] = [
        {
            id: "hub",
            header: t("colHub"),
            cellClassName: "min-w-[200px] whitespace-normal",
            render: (hub) => {
                const code = hub.hubId ? hubCodeMap.get(hub.hubId) : undefined;
                return (
                    <div className="flex flex-col gap-0.5 min-w-0">
                        {code && (
                            <span className="font-mono text-xs font-bold text-[var(--color-text-primary)]">
                                {code}
                            </span>
                        )}
                        <span
                            className={
                                code
                                    ? "text-xs text-[var(--color-text-secondary)] leading-snug"
                                    : "text-xs font-semibold text-[var(--color-text-primary)] leading-snug"
                            }
                        >
                            {hub.hubName || t("vertiportHubFallback")}
                        </span>
                    </div>
                );
            },
        },
        {
            id: "readiness",
            header: t("colReadiness"),
            render: (hub) => {
                const { readinessStatus } = resolveHubReadiness(hub);
                const label =
                    readinessStatus === "active"
                        ? t("ready")
                        : readinessStatus === "low_stock"
                          ? t("lowStock")
                          : t("standby");
                return <StatusBadge status={readinessStatus} label={label} />;
            },
        },
        {
            id: "allocation",
            header: t("colAllocation"),
            cellClassName: "min-w-[190px] whitespace-normal",
            render: (hub) => {
                const meta = resolveHubReadiness(hub);
                const secondary = formatBreakdownLine(meta);
                return (
                    <div className="flex flex-col gap-0.5">
                        <span
                            className={`text-xs font-sans tabular-nums ${
                                meta.readinessStatus === "low_stock"
                                    ? "font-semibold text-[#92400E]"
                                    : "font-semibold text-[var(--color-text-primary)]"
                            }`}
                        >
                            <span className="font-mono">
                                {meta.available}/{meta.total}
                            </span>{" "}
                            <span className="font-normal text-[var(--color-text-secondary)]">
                                {t("availShort").toLowerCase()}
                            </span>
                        </span>
                        {secondary && (
                            <span className="text-[11px] font-sans text-[var(--color-text-muted)] tabular-nums">
                                {secondary}
                            </span>
                        )}
                    </div>
                );
            },
        },
        {
            id: "padLoad",
            header: t("colPadLoad"),
            headerClassName: "w-[160px]",
            render: (hub) => {
                const { utilizationPct, readinessStatus } = resolveHubReadiness(hub);
                const isWarn = utilizationPct >= 85 || readinessStatus === "low_stock";
                return (
                    <div className="flex items-center gap-2.5 min-w-[120px]">
                        <div className="h-1.5 flex-1 rounded-[2px] bg-slate-200/80 overflow-hidden">
                            <div
                                className={`h-full transition-[width] duration-200 ${
                                    isWarn ? "bg-[#B45309]" : "bg-[var(--color-accent)]"
                                }`}
                                style={{ width: `${utilizationPct}%` }}
                            />
                        </div>
                        <span className="font-mono text-xs font-semibold text-[var(--color-text-primary)] tabular-nums w-9 text-right">
                            {utilizationPct}%
                        </span>
                    </div>
                );
            },
        },
        {
            id: "roster",
            header: t("colRoster"),
            align: "right",
            stopPropagation: true,
            render: (hub) => {
                const total = hub.totalDrones ?? 0;
                if (!hub.hubId || total === 0) {
                    return (
                        <span className="text-xs font-sans text-[var(--color-text-muted)]">
                            {t("noStationedAircraft")}
                        </span>
                    );
                }
                return (
                    <button
                        type="button"
                        onClick={() => setSelectedHub(hub)}
                        className="text-xs font-sans font-semibold text-[var(--color-accent-hover)] hover:underline cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded-[2px]"
                    >
                        {t("viewStationedAircraft", { total })}
                    </button>
                );
            },
        },
    ];

    const emptyState = (
        <EmptyState icon={Building2} title={t("noHubDataTitle")} description={t("noHubDataDesc")} />
    );

    return (
        <>
            <DataTable
                items={visibleStatuses}
                columns={columns}
                getRowKey={(hub) => hub.hubId || hub.hubName || "hub"}
                loading={loading}
                loadingMessage={t("loadingSr")}
                onRowClick={(hub) => {
                    if (hub.hubId && (hub.totalDrones ?? 0) > 0) {
                        setSelectedHub(hub);
                    }
                }}
                emptyState={emptyState}
                mobileLayout="divide"
                renderMobileCard={(hub) => {
                    const meta = resolveHubReadiness(hub);
                    const code = hub.hubId ? hubCodeMap.get(hub.hubId) : undefined;
                    const secondary = formatBreakdownLine(meta);
                    const statusLabel =
                        meta.readinessStatus === "active"
                            ? t("ready")
                            : meta.readinessStatus === "low_stock"
                              ? t("lowStock")
                              : t("standby");

                    return (
                        <div className="px-4 py-3 flex items-start justify-between gap-3 bg-white">
                            <div className="min-w-0 flex-1 space-y-1">
                                <div className="flex flex-wrap items-center gap-2">
                                    {code && (
                                        <span className="font-mono text-xs font-bold text-[var(--color-text-primary)]">
                                            {code}
                                        </span>
                                    )}
                                    <StatusBadge
                                        status={meta.readinessStatus}
                                        label={statusLabel}
                                    />
                                </div>
                                <div className="text-xs font-medium text-[var(--color-text-secondary)]">
                                    {hub.hubName || t("vertiportHubFallback")}
                                </div>
                                <div className="text-xs font-sans text-[var(--color-text-muted)] tabular-nums">
                                    {t("dronesAvailableCount", {
                                        available: meta.available,
                                        total: meta.total,
                                    })}
                                    {secondary ? ` · ${secondary}` : ""}
                                    {` · ${t("padUtilizationPct", { pct: meta.utilizationPct })}`}
                                </div>
                            </div>
                            {hub.hubId && meta.total > 0 && (
                                <button
                                    type="button"
                                    onClick={() => setSelectedHub(hub)}
                                    className="min-h-11 px-2 inline-flex items-center text-xs font-sans font-semibold text-[var(--color-accent-hover)] hover:underline shrink-0"
                                >
                                    {t("viewStationedAircraft", { total: meta.total })}
                                </button>
                            )}
                        </div>
                    );
                }}
            />

            <HubAircraftSlideOver
                key={selectedHub?.hubId ?? "closed"}
                hub={selectedHub}
                hubCode={selectedHubCode}
                onClose={() => setSelectedHub(null)}
            />
        </>
    );
}
