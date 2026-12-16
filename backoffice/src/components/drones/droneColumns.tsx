import type { useTranslations } from "next-intl";
import {
    ActionMenu,
    StatusBadge,
    type ActionMenuItem,
    type DataTableColumn,
} from "@/components/ui";
import { formatHubName, formatNullable } from "@/utils";
import { DEFAULT_DRONE_STATUS, type Drone } from "@/types";

type DroneTableTranslator = ReturnType<typeof useTranslations<"drones.table">>;

export interface DroneColumnParams {
    t: DroneTableTranslator;
    hubMap: Map<string, string>;
    canEdit: boolean;
    hasActions: boolean;
    onEditDrone: (drone: Drone) => void;
    getActions: (drone: Drone) => ActionMenuItem[];
}

export function resolveDroneRowDisplay(
    drone: Drone,
    t: DroneTableTranslator,
    hubMap: Map<string, string>
) {
    const regText = drone.registrationNumber || drone.id;
    const mfgText = drone.manufacturer || t("unknownManufacturer");
    const modelText = drone.model || "--";
    const hubText = formatHubName(drone.homeHub, drone.homeHubId, hubMap, t("unassignedHub"));
    const isAwayFromHome = Boolean(drone.currentHubId && drone.currentHubId !== drone.homeHubId);
    const currentHubLabel = isAwayFromHome
        ? hubMap.get(drone.currentHubId!) || drone.currentHubId!.slice(0, 8)
        : null;
    const hubTooltip = currentHubLabel
        ? t("currentHubTooltip", { home: hubText, current: currentHubLabel })
        : hubText;
    const payloadPart = formatNullable(drone.maxPayload, (val) => `${val} kg`);
    const batteryWhPart =
        drone.batteryCapacityWh != null ? `${Math.round(drone.batteryCapacityWh)} Wh` : null;
    const primarySpecs = batteryWhPart ? `${payloadPart} · ${batteryWhPart}` : payloadPart;

    const specsTooltipParts: string[] = [primarySpecs];
    if (drone.currentBatteryPct != null) {
        specsTooltipParts.push(t("chargeTooltip", { pct: Math.round(drone.currentBatteryPct) }));
    }
    if (drone.totalFlightHours != null) {
        specsTooltipParts.push(t("hoursTooltip", { hours: drone.totalFlightHours.toFixed(1) }));
    }
    const idComplianceStatus = drone.cta2063Compliant
        ? "cta2063_verified"
        : drone.vnRegistrationCompliant
          ? "vn_reg_verified"
          : "id_unverified";

    return {
        regText,
        mfgText,
        modelText,
        hubText,
        hubTooltip,
        primarySpecs,
        specsTooltip: specsTooltipParts.join(" · "),
        idComplianceStatus,
    };
}

export function buildDroneColumns({
    t,
    hubMap,
    canEdit,
    hasActions,
    onEditDrone,
    getActions,
}: DroneColumnParams): DataTableColumn<Drone>[] {
    const columns: DataTableColumn<Drone>[] = [
        {
            id: "registration",
            header: t("colRegistration"),
            cellClassName: "min-w-[175px] max-w-[230px] whitespace-normal",
            tooltip: (drone) => drone.registrationNumber || drone.id,
            render: (drone) => {
                const { regText, idComplianceStatus } = resolveDroneRowDisplay(drone, t, hubMap);
                return (
                    <div className="flex flex-col items-start gap-0.5 min-w-0">
                        {canEdit ? (
                            <button
                                type="button"
                                onClick={(e) => {
                                    e.stopPropagation();
                                    onEditDrone(drone);
                                }}
                                className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline text-left truncate max-w-full block focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded cursor-pointer"
                            >
                                {regText}
                            </button>
                        ) : (
                            <span className="font-mono font-bold text-[var(--color-text-primary)] truncate max-w-full">
                                {regText}
                            </span>
                        )}
                        {drone.vnRegistrationId && (
                            <span className="text-[11px] font-mono text-[var(--color-text-muted)] truncate max-w-full">
                                {drone.vnRegistrationId}
                            </span>
                        )}
                        <StatusBadge status={idComplianceStatus} />
                    </div>
                );
            },
        },
        {
            id: "manufacturer",
            header: t("colManufacturer"),
            darkText: true,
            truncate: true,
            cellClassName: "max-w-[115px]",
            tooltip: (drone) => drone.manufacturer || t("unknownManufacturer"),
            render: (drone) => drone.manufacturer || t("unknownManufacturer"),
        },
        {
            id: "model",
            header: t("colModel"),
            muted: true,
            truncate: true,
            cellClassName: "max-w-[215px]",
            tooltip: (drone) => drone.model || "--",
            render: (drone) => drone.model || "--",
        },
        {
            id: "homeHub",
            header: t("colHomeHub"),
            muted: true,
            truncate: true,
            cellClassName: "max-w-[160px]",
            tooltip: (drone) => resolveDroneRowDisplay(drone, t, hubMap).hubTooltip,
            render: (drone) => resolveDroneRowDisplay(drone, t, hubMap).hubText,
        },
        {
            id: "status",
            header: t("colStatus"),
            render: (drone) => <StatusBadge status={drone.status ?? DEFAULT_DRONE_STATUS} />,
        },
        {
            id: "specs",
            header: t("colSpecs"),
            cellClassName: "whitespace-normal",
            tooltip: (drone) => resolveDroneRowDisplay(drone, t, hubMap).specsTooltip,
            render: (drone) => {
                const { primarySpecs } = resolveDroneRowDisplay(drone, t, hubMap);
                return (
                    <div className="flex flex-col items-start gap-1">
                        <span className="font-mono font-semibold text-xs text-[var(--color-text-primary)] tabular-nums">
                            {primarySpecs}
                        </span>
                        {(drone.mtowClass || drone.registrationAuthority) && (
                            <div className="flex flex-wrap items-center gap-x-2.5 gap-y-0.5">
                                {drone.mtowClass && <StatusBadge status={drone.mtowClass} />}
                                {drone.registrationAuthority && (
                                    <StatusBadge status={drone.registrationAuthority} />
                                )}
                            </div>
                        )}
                    </div>
                );
            },
        },
    ];

    if (hasActions) {
        columns.push({
            id: "actions",
            header: t("colActions"),
            align: "right",
            stopPropagation: true,
            render: (drone) => <ActionMenu items={getActions(drone)} />,
        });
    }

    return columns;
}

export function renderDroneMobileCard(drone: Drone, params: DroneColumnParams) {
    const { regText, mfgText, modelText, hubText, idComplianceStatus } = resolveDroneRowDisplay(
        drone,
        params.t,
        params.hubMap
    );
    return (
        <div className="px-4 py-3 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors">
            <div className="min-w-0 flex-1 space-y-1">
                <div className="flex flex-wrap items-center gap-2">
                    {params.canEdit ? (
                        <button
                            type="button"
                            onClick={() => params.onEditDrone(drone)}
                            className="min-h-11 inline-flex items-center font-mono text-sm font-bold text-[var(--color-accent-hover)] hover:underline text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                        >
                            {regText}
                        </button>
                    ) : (
                        <span className="font-mono text-sm font-bold text-[var(--color-text-primary)]">
                            {regText}
                        </span>
                    )}
                    <StatusBadge status={drone.status ?? DEFAULT_DRONE_STATUS} />
                    <StatusBadge status={idComplianceStatus} />
                </div>
                <div className="text-xs text-[var(--color-text-secondary)] truncate">
                    {mfgText} · {modelText}
                </div>
                {(drone.mtowClass || drone.registrationAuthority) && (
                    <div className="flex flex-wrap items-center gap-x-2.5 gap-y-0.5">
                        {drone.mtowClass && <StatusBadge status={drone.mtowClass} />}
                        {drone.registrationAuthority && (
                            <StatusBadge status={drone.registrationAuthority} />
                        )}
                    </div>
                )}
                <div className="text-[11px] font-mono text-[var(--color-text-muted)] truncate">
                    {hubText}
                    {drone.vnRegistrationId ? ` · ${drone.vnRegistrationId}` : ""}
                </div>
            </div>
            {params.hasActions && (
                <div className="shrink-0">
                    <ActionMenu items={params.getActions(drone)} />
                </div>
            )}
        </div>
    );
}
