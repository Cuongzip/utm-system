import type { useTranslations } from "next-intl";
import {
    ActionMenu,
    StatusBadge,
    TableCell,
    TableRow,
    type ActionMenuItem,
    type DataTableColumn,
} from "@/components/ui";
import { formatAltitude, formatCoordinates, formatDistance } from "@/utils";
import {
    ACTIVE_HUB_STATUS,
    HUB_AIRSPACE_DEFAULTS,
    type Hub,
    type HubOperationalMetrics,
} from "@/types";
import { cn } from "@/lib";

type HubsTableTranslator = ReturnType<typeof useTranslations<"hubs.table">>;

export interface HubColumnParams {
    compact: boolean;
    selectedHubId: string | null;
    hubMetricsMap: Record<string, HubOperationalMetrics>;
    t: HubsTableTranslator;
    onSelectHub: (hub: Hub) => void;
    getActions: (hub: Hub) => ActionMenuItem[];
}

export function resolveHubDisplayMeta(
    hub: Hub,
    hubMetricsMap: Record<string, HubOperationalMetrics>
) {
    const radius = formatDistance(hub.airspaceRadius);
    const altitude = formatAltitude(hub.altitudeMsl);
    const coords = formatCoordinates(hub.location);
    const floor = hub.airspaceFloor ?? HUB_AIRSPACE_DEFAULTS.airspaceFloor;
    const ceiling = hub.airspaceCeiling ?? HUB_AIRSPACE_DEFAULTS.airspaceCeiling;
    const capacity = hub.maxSimultaneousDrones ?? HUB_AIRSPACE_DEFAULTS.maxSimultaneousDrones;
    const metrics = hubMetricsMap[hub.id] ?? { activeFlights: 0, stationedDrones: 0 };
    const loadRatio = capacity > 0 ? Math.min((metrics.activeFlights / capacity) * 100, 100) : 0;
    const barColor =
        loadRatio >= 90
            ? "bg-[var(--color-status-alert-text)]"
            : loadRatio >= 70
              ? "bg-[var(--color-status-connecting-text)]"
              : "bg-[var(--color-accent)]";
    const complianceStatus =
        hub.geometryCompliant === true
            ? "geometry_compliant"
            : hub.geometryCompliant === false
              ? "geometry_non_compliant"
              : "geometry_unverified";
    const padDimsLabel =
        hub.tlofDiameterM != null || hub.fatoDiameterM != null
            ? `${hub.tlofDiameterM ?? "--"}/${hub.fatoDiameterM ?? "--"} m`
            : null;
    return {
        radius,
        altitude,
        coords,
        floor,
        ceiling,
        capacity,
        metrics,
        loadRatio,
        barColor,
        complianceStatus,
        padDimsLabel,
    };
}

export function buildHubColumns({
    compact,
    selectedHubId,
    hubMetricsMap,
    t,
    onSelectHub,
    getActions,
}: HubColumnParams): DataTableColumn<Hub>[] {
    const compactCellClass = compact ? "px-2.5 first:pl-3.5 last:pr-3" : undefined;

    const columns: DataTableColumn<Hub>[] = [
        {
            id: "hub",
            header: t("colHub"),
            headerClassName: cn(compact ? "min-w-[155px]" : "min-w-[200px]", compactCellClass),
            cellClassName: cn("whitespace-normal", compactCellClass),
            render: (hub) => {
                const isSelected = selectedHubId === hub.id;
                const { coords, altitude, complianceStatus } = resolveHubDisplayMeta(
                    hub,
                    hubMetricsMap
                );
                return (
                    <div className="flex flex-col gap-0.5 min-w-0">
                        <div className="flex items-center gap-1.5">
                            {isSelected && (
                                <span
                                    className="w-1.5 h-1.5 rounded-full bg-[var(--color-accent)] shrink-0"
                                    aria-hidden="true"
                                />
                            )}
                            <button
                                type="button"
                                onClick={(e) => {
                                    e.stopPropagation();
                                    onSelectHub(hub);
                                }}
                                className="font-mono text-[13px] font-semibold text-[var(--color-accent-hover)] hover:underline tracking-tight text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                            >
                                {hub.code || "--"}
                            </button>
                        </div>
                        <span className="text-xs text-[var(--color-text-secondary)] leading-snug">
                            {hub.name}
                        </span>
                        {compact && (
                            <>
                                <span className="text-[11px] font-mono tabular-nums text-[var(--color-text-muted)] whitespace-nowrap">
                                    {coords} · {altitude}
                                </span>
                                <div className="flex flex-wrap items-center gap-x-2.5 gap-y-0.5 pt-0.5">
                                    {hub.vertiportClass && (
                                        <StatusBadge status={hub.vertiportClass} />
                                    )}
                                    <StatusBadge status={complianceStatus} />
                                </div>
                            </>
                        )}
                    </div>
                );
            },
        },
        {
            id: "status",
            header: t("colStatus"),
            headerClassName: cn(compact ? "w-[88px]" : "w-[108px]", compactCellClass),
            cellClassName: compactCellClass,
            render: (hub) => <StatusBadge status={hub.status ?? ACTIVE_HUB_STATUS} />,
        },
    ];

    if (!compact) {
        columns.push({
            id: "location",
            header: t("colLocationAlt"),
            headerClassName: "w-[170px]",
            render: (hub) => {
                const { coords, altitude } = resolveHubDisplayMeta(hub, hubMetricsMap);
                return (
                    <div className="flex flex-col gap-0.5 font-mono tabular-nums">
                        <span className="text-xs text-slate-800">{coords}</span>
                        <span className="text-[11px] text-slate-500">{altitude} MSL</span>
                    </div>
                );
            },
        });
    }

    columns.push(
        {
            id: "load",
            header: t("colLoadCap"),
            headerClassName: cn(compact ? "w-[102px]" : "w-[126px]", compactCellClass),
            cellClassName: compactCellClass,
            render: (hub) => {
                const { metrics, capacity, loadRatio, barColor } = resolveHubDisplayMeta(
                    hub,
                    hubMetricsMap
                );
                return (
                    <div
                        className={cn(
                            "flex flex-col gap-1",
                            compact ? "min-w-[82px]" : "min-w-[96px]"
                        )}
                    >
                        <div className="flex items-baseline justify-between gap-1.5 font-mono tabular-nums">
                            <span className="text-xs font-semibold text-slate-900">
                                {metrics.activeFlights}/{capacity}
                            </span>
                            <span className="text-[10px] text-slate-500">
                                {metrics.stationedDrones === 1
                                    ? t("droneSingular", { count: metrics.stationedDrones })
                                    : t("dronePlural", { count: metrics.stationedDrones })}
                            </span>
                        </div>
                        <div className="h-1.5 w-full rounded-full bg-slate-200/80 overflow-hidden">
                            <div
                                className={cn(
                                    "h-full rounded-full transition-[width] duration-200",
                                    barColor
                                )}
                                style={{ width: `${loadRatio}%` }}
                            />
                        </div>
                    </div>
                );
            },
        },
        {
            id: "airspace",
            header: t("colAirspace"),
            headerClassName: cn(compact ? "w-[84px]" : "w-[116px]", compactCellClass),
            cellClassName: compactCellClass,
            render: (hub) => {
                const { radius, floor, ceiling } = resolveHubDisplayMeta(hub, hubMetricsMap);
                return (
                    <div className="flex flex-col gap-0.5 font-mono tabular-nums">
                        <span className="text-xs font-semibold text-slate-900">{radius}</span>
                        <span className="text-[11px] text-[var(--color-text-muted)]">
                            {floor}–{ceiling} m
                        </span>
                    </div>
                );
            },
        }
    );

    if (!compact) {
        columns.push({
            id: "geometry",
            header: t("colGeometry"),
            headerClassName: "w-[196px]",
            render: (hub) => {
                const { complianceStatus, padDimsLabel } = resolveHubDisplayMeta(
                    hub,
                    hubMetricsMap
                );
                return (
                    <div className="flex flex-col items-start gap-1">
                        {hub.vertiportClass && <StatusBadge status={hub.vertiportClass} />}
                        <StatusBadge status={complianceStatus} />
                        {padDimsLabel && (
                            <span className="text-[11px] font-mono tabular-nums text-[var(--color-text-muted)]">
                                TLOF/FATO {padDimsLabel}
                            </span>
                        )}
                    </div>
                );
            },
        });
    }

    columns.push({
        id: "actions",
        header: t("colActions"),
        align: "right",
        headerClassName: cn(compact ? "w-[72px]" : "w-[76px]", compactCellClass),
        cellClassName: compactCellClass,
        stopPropagation: true,
        render: (hub) => (
            <ActionMenu
                items={getActions(hub)}
                ariaLabel={t("actionsForAria", { hub: hub.code || hub.name || hub.id })}
            />
        ),
    });

    return columns;
}

export function renderHubMobileCard(
    hub: Hub,
    params: Pick<
        HubColumnParams,
        "selectedHubId" | "hubMetricsMap" | "t" | "onSelectHub" | "getActions"
    >
) {
    const isSelected = params.selectedHubId === hub.id;
    const { radius, capacity, metrics, complianceStatus, padDimsLabel } = resolveHubDisplayMeta(
        hub,
        params.hubMetricsMap
    );
    return (
        <div
            className={cn(
                "px-4 py-3 flex items-start justify-between gap-3 transition-colors",
                isSelected ? "bg-[var(--color-accent-tint)]/60" : "bg-white"
            )}
        >
            <button
                type="button"
                onClick={() => params.onSelectHub(hub)}
                className="min-w-0 flex-1 min-h-11 py-1 text-left space-y-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded group"
            >
                <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-sm font-bold text-[var(--color-accent-hover)] group-hover:underline">
                        {hub.code || "--"}
                    </span>
                    <StatusBadge status={hub.status ?? ACTIVE_HUB_STATUS} />
                    {hub.vertiportClass && <StatusBadge status={hub.vertiportClass} />}
                    <StatusBadge status={complianceStatus} />
                </div>
                <div className="text-xs font-medium text-[var(--color-text-primary)] truncate">
                    {hub.name}
                </div>
                <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] font-mono text-[var(--color-text-muted)]">
                    <span>
                        {metrics.activeFlights}/{capacity}
                    </span>
                    <span>{radius}</span>
                    {padDimsLabel && <span>{padDimsLabel}</span>}
                </div>
            </button>
            <div className="shrink-0">
                <ActionMenu
                    items={params.getActions(hub)}
                    ariaLabel={params.t("actionsForAria", { hub: hub.code || hub.name || hub.id })}
                />
            </div>
        </div>
    );
}

export function renderHubDesktopLoading(colSpan: number) {
    return Array.from({ length: 5 }).map((_, idx) => (
        <TableRow key={`hub-skeleton-${idx}`}>
            <TableCell colSpan={colSpan} className="py-3.5">
                <div className="flex items-center justify-between gap-4 animate-pulse">
                    <div className="flex flex-col gap-1.5 flex-1">
                        <div className="h-3.5 w-28 rounded bg-slate-200" />
                        <div className="h-3 w-48 rounded bg-slate-100" />
                    </div>
                    <div className="h-4 w-16 rounded bg-slate-100" />
                    <div className="h-4 w-20 rounded bg-slate-100" />
                    <div className="h-7 w-7 rounded bg-slate-100" />
                </div>
            </TableCell>
        </TableRow>
    ));
}
