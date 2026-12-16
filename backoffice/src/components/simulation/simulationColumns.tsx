import type { useTranslations } from "next-intl";
import Link from "next/link";
import {
    ActionMenu,
    StatusBadge,
    type ActionMenuItem,
    type DataTableColumn,
} from "@/components/ui";
import { formatDistance } from "@/utils";
import { DEFAULT_SIMULATION_STATUS, type Flight, type SimulationSession } from "@/types";

type SimulationTableTranslator = ReturnType<typeof useTranslations<"simulation.table">>;

export interface SimulationColumnParams {
    t: SimulationTableTranslator;
    flightMap: Map<string, Flight>;
    droneMap: Map<string, string>;
    getActions: (session: SimulationSession) => ActionMenuItem[];
}

export function resolveSimulationRowDisplay(
    session: SimulationSession,
    flightMap: Map<string, Flight>,
    droneMap: Map<string, string>
) {
    const flight = session.flightId ? flightMap.get(session.flightId) : undefined;
    const flightNumText =
        flight?.flightNumber ||
        (session.flightId ? `FLT-${session.flightId.slice(0, 8).toUpperCase()}` : "--");
    const shortSessionTag = session.id ? `SIM-${session.id.slice(0, 6).toUpperCase()}` : "--";
    const effectiveDroneId = session.droneId || flight?.droneId;
    const droneRegText = effectiveDroneId
        ? droneMap.get(effectiveDroneId) || `DRN-${effectiveDroneId.slice(0, 8).toUpperCase()}`
        : "--";
    const speedScaleText = `${(session.speed ?? 15).toFixed(1)} m/s (${(session.timeScale ?? 1).toFixed(1)}x)`;
    const battery = session.currentBattery ?? 100;
    const batteryColor =
        battery > 50
            ? "text-[var(--color-status-online-text)] font-semibold"
            : battery > 20
              ? "text-[var(--color-status-connecting-text)] font-semibold"
              : "text-[var(--color-status-alert-text)] font-semibold";
    const progress = Math.min(100, Math.max(0, session.progress ?? 0));
    const distText =
        session.traveledDistance != null
            ? `${formatDistance(session.traveledDistance)} / ${formatDistance(session.totalDistance ?? 0)}`
            : "";

    return {
        flightNumText,
        shortSessionTag,
        droneRegText,
        speedScaleText,
        battery,
        batteryColor,
        progress,
        distText,
    };
}

export function buildSimulationColumns({
    t,
    flightMap,
    droneMap,
    getActions,
}: SimulationColumnParams): DataTableColumn<SimulationSession>[] {
    return [
        {
            id: "flightSession",
            header: t("colFlightSession"),
            truncate: true,
            cellClassName: "min-w-[190px] max-w-[235px]",
            tooltip: (session) =>
                t("rowTooltip", {
                    flight: resolveSimulationRowDisplay(session, flightMap, droneMap).flightNumText,
                    id: session.id,
                }),
            render: (session) => {
                const { flightNumText, shortSessionTag } = resolveSimulationRowDisplay(
                    session,
                    flightMap,
                    droneMap
                );
                return (
                    <div className="flex flex-col min-w-0">
                        <Link
                            href={`/dashboard/simulation/${session.id}`}
                            onClick={(e) => e.stopPropagation()}
                            className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline truncate focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                        >
                            {flightNumText}
                        </Link>
                        <span className="text-[11px] font-mono text-[var(--color-text-muted)]">
                            {shortSessionTag}
                        </span>
                    </div>
                );
            },
        },
        {
            id: "drone",
            header: t("colDrone"),
            mono: true,
            darkText: true,
            truncate: true,
            cellClassName: "min-w-[140px] max-w-[180px]",
            tooltip: (session) =>
                resolveSimulationRowDisplay(session, flightMap, droneMap).droneRegText,
            render: (session) =>
                resolveSimulationRowDisplay(session, flightMap, droneMap).droneRegText,
        },
        {
            id: "status",
            header: t("colStatus"),
            render: (session) => (
                <StatusBadge status={session.status ?? DEFAULT_SIMULATION_STATUS} />
            ),
        },
        {
            id: "speedScale",
            header: t("colSpeedScale"),
            mono: true,
            darkText: true,
            render: (session) =>
                resolveSimulationRowDisplay(session, flightMap, droneMap).speedScaleText,
        },
        {
            id: "battery",
            header: t("colBattery"),
            mono: true,
            render: (session) => {
                const { battery, batteryColor } = resolveSimulationRowDisplay(
                    session,
                    flightMap,
                    droneMap
                );
                return <span className={batteryColor}>{battery.toFixed(0)}%</span>;
            },
        },
        {
            id: "progress",
            header: t("colProgress"),
            render: (session) => {
                const { progress, distText } = resolveSimulationRowDisplay(
                    session,
                    flightMap,
                    droneMap
                );
                return (
                    <div className="flex flex-col gap-1 w-full min-w-[120px] max-w-[160px]">
                        <div className="flex justify-between text-[11px] font-mono tabular-nums">
                            <span className="text-[var(--color-text-secondary)] font-medium">
                                {progress.toFixed(1)}%
                            </span>
                            <span className="text-[var(--color-text-muted)] text-[10px]">
                                {distText}
                            </span>
                        </div>
                        <div className="w-full h-1.5 bg-slate-200 rounded-full overflow-hidden">
                            <div
                                className="h-full bg-[var(--color-accent)] rounded-full transition-all duration-300"
                                style={{ width: `${progress}%` }}
                            />
                        </div>
                    </div>
                );
            },
        },
        {
            id: "actions",
            header: t("colActions"),
            align: "right",
            stopPropagation: true,
            render: (session) => <ActionMenu items={getActions(session)} />,
        },
    ];
}

export function renderSimulationMobileCard(
    session: SimulationSession,
    params: Pick<SimulationColumnParams, "flightMap" | "droneMap" | "getActions">
) {
    const { flightNumText, droneRegText, battery, batteryColor, progress } =
        resolveSimulationRowDisplay(session, params.flightMap, params.droneMap);
    return (
        <div className="px-4 py-2.5 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors">
            <Link
                href={`/dashboard/simulation/${session.id}`}
                className="min-w-0 flex-1 min-h-11 py-1 space-y-1.5 block focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded group"
            >
                <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-sm font-bold text-[var(--color-accent-hover)] group-hover:underline break-all">
                        {flightNumText}
                    </span>
                    <StatusBadge status={session.status ?? DEFAULT_SIMULATION_STATUS} />
                </div>
                <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] font-mono text-[var(--color-text-secondary)]">
                    <span>{droneRegText}</span>
                    <span className={batteryColor}>{battery.toFixed(0)}%</span>
                    <span>{progress.toFixed(1)}%</span>
                </div>
            </Link>
            <div className="shrink-0">
                <ActionMenu items={params.getActions(session)} />
            </div>
        </div>
    );
}
