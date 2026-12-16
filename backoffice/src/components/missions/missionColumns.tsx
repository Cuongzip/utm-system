import type { useTranslations } from "next-intl";
import {
    ActionMenu,
    StatusBadge,
    type ActionMenuItem,
    type DataTableColumn,
} from "@/components/ui";
import { DEFAULT_MISSION_STATUS, type Mission } from "@/types";
import { formatDate, formatHubName, formatMissionSchedule, formatNullable } from "@/utils";

type MissionsTranslator = ReturnType<typeof useTranslations<"missions">>;

export interface MissionColumnParams {
    t: MissionsTranslator;
    hubMap: Map<string, string>;
    onSelectMission: (mission: Mission) => void;
    getActions: (mission: Mission) => ActionMenuItem[];
}

export function resolveMissionRowDisplay(mission: Mission, hubMap: Map<string, string>) {
    return {
        depName: formatHubName(mission.departureHub, mission.departureHubId, hubMap),
        arrName: formatHubName(mission.arrivalHub, mission.arrivalHubId, hubMap),
        waypointCount: mission.waypointCount ?? mission.waypoints?.length ?? 0,
        scheduleLabel: formatMissionSchedule(mission.scheduleType),
    };
}

export function buildMissionColumns({
    t,
    hubMap,
    onSelectMission,
    getActions,
}: MissionColumnParams): DataTableColumn<Mission>[] {
    return [
        {
            id: "code",
            header: t("table.code"),
            mono: true,
            bold: true,
            darkText: true,
            cellClassName: "min-w-[160px] whitespace-nowrap",
            render: (mission) => (
                <button
                    type="button"
                    onClick={(e) => {
                        e.stopPropagation();
                        onSelectMission(mission);
                    }}
                    className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                >
                    {formatNullable(mission.code)}
                </button>
            ),
        },
        {
            id: "name",
            header: t("table.mission"),
            truncate: true,
            bold: true,
            cellClassName: "max-w-[210px]",
            tooltip: (mission) => mission.name || mission.id,
            render: (mission) => (
                <span className="font-semibold text-[var(--color-text-primary)]">
                    {mission.name || t("untitledMission")}
                </span>
            ),
        },
        {
            id: "status",
            header: t("table.status"),
            render: (mission) => <StatusBadge status={mission.status ?? DEFAULT_MISSION_STATUS} />,
        },
        {
            id: "route",
            header: t("table.route"),
            truncate: true,
            cellClassName: "max-w-[195px]",
            tooltip: (mission) => {
                const { depName, arrName } = resolveMissionRowDisplay(mission, hubMap);
                return `${depName} → ${arrName}`;
            },
            render: (mission) => {
                const { depName, arrName } = resolveMissionRowDisplay(mission, hubMap);
                return (
                    <div className="flex flex-col text-xs min-w-0">
                        <span className="font-medium text-[var(--color-text-primary)] truncate">
                            {depName}
                        </span>
                        <span className="text-[var(--color-text-muted)] font-mono text-[11px] truncate">
                            → {arrName}
                        </span>
                    </div>
                );
            },
        },
        {
            id: "schedule",
            header: t("table.schedule"),
            cellClassName: "whitespace-nowrap",
            render: (mission) => (
                <span className="text-xs text-[var(--color-text-secondary)] font-medium">
                    {formatMissionSchedule(mission.scheduleType)}
                </span>
            ),
        },
        {
            id: "wps",
            header: t("table.wps"),
            mono: true,
            darkText: true,
            render: (mission) => mission.waypointCount ?? mission.waypoints?.length ?? 0,
        },
        {
            id: "created",
            header: t("table.created"),
            mono: true,
            darkText: true,
            cellClassName: "whitespace-nowrap",
            render: (mission) => (
                <span className="text-xs text-[var(--color-text-muted)]">
                    {formatDate(mission.createdOn)}
                </span>
            ),
        },
        {
            id: "actions",
            header: t("table.actions"),
            align: "right",
            stopPropagation: true,
            render: (mission) => <ActionMenu items={getActions(mission)} />,
        },
    ];
}

export function renderMissionMobileCard(mission: Mission, params: MissionColumnParams) {
    const { depName, arrName, waypointCount, scheduleLabel } = resolveMissionRowDisplay(
        mission,
        params.hubMap
    );
    return (
        <div className="px-4 py-2.5 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors">
            <button
                type="button"
                onClick={() => params.onSelectMission(mission)}
                className="min-w-0 flex-1 min-h-11 py-1 text-left space-y-1 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded group"
            >
                <div className="flex flex-wrap items-center gap-2">
                    <span className="font-mono text-sm font-bold text-[var(--color-accent-hover)] group-hover:underline">
                        {formatNullable(mission.code)}
                    </span>
                    <StatusBadge status={mission.status ?? DEFAULT_MISSION_STATUS} />
                </div>
                <div className="text-xs font-semibold text-[var(--color-text-primary)] truncate">
                    {mission.name || params.t("untitledMission")}
                </div>
                <div className="text-xs text-[var(--color-text-secondary)] truncate">
                    {depName} → {arrName}
                </div>
                <div className="flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] font-mono text-[var(--color-text-muted)]">
                    <span>{scheduleLabel}</span>
                    <span>{waypointCount} WPs</span>
                    <span>{formatDate(mission.createdOn)}</span>
                </div>
            </button>
            <div className="shrink-0">
                <ActionMenu items={params.getActions(mission)} />
            </div>
        </div>
    );
}
