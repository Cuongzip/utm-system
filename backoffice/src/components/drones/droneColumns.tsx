import { useLocale, type useTranslations } from "next-intl";
import {
    ActionMenu,
    StatusBadge,
    type ActionMenuItem,
    type DataTableColumn,
} from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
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
    hubMap: Map<string, string>,
    locale: AppLocale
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
        : undefined;
    const payloadPart = formatNullable(drone.maxPayload, (val) => `${val} kg`);
    const batteryWhPart =
        drone.batteryCapacityWh != null ? `${Math.round(drone.batteryCapacityWh)} Wh` : null;
    const primarySpecs = batteryWhPart ? `${payloadPart} · ${batteryWhPart}` : payloadPart;

    const extraSpecsParts: string[] = [];
    if (drone.currentBatteryPct != null) {
        extraSpecsParts.push(t("chargeTooltip", { pct: Math.round(drone.currentBatteryPct) }));
    }
    if (drone.totalFlightHours != null) {
        extraSpecsParts.push(t("hoursTooltip", { hours: drone.totalFlightHours.toFixed(1) }));
    }

    const mtowLabel = drone.mtowClass
        ? (translateStatusLabel(drone.mtowClass, locale) ?? formatStatusFallback(drone.mtowClass))
        : null;
    const authorityLabel = drone.registrationAuthority
        ? (translateStatusLabel(drone.registrationAuthority, locale) ??
          formatStatusFallback(drone.registrationAuthority))
        : null;
    const aircraftSubtitle = mtowLabel ? `${mfgText} · ${mtowLabel}` : mfgText;

    const idComplianceStatus = drone.cta2063Compliant
        ? "cta2063_verified"
        : drone.vnRegistrationCompliant
          ? "vn_reg_verified"
          : "id_unverified";

    return {
        regText,
        mfgText,
        modelText,
        aircraftSubtitle,
        hubText,
        hubTooltip,
        primarySpecs,
        extraSpecsLine: extraSpecsParts.join(" · "),
        authorityLabel,
        idComplianceStatus,
    };
}

function DroneRegistrationCell({ drone, params }: { drone: Drone; params: DroneColumnParams }) {
    const locale = useLocale() as AppLocale;
    const { regText } = resolveDroneRowDisplay(drone, params.t, params.hubMap, locale);
    return (
        <div className="flex flex-col items-start gap-0.5 min-w-0">
            {params.canEdit ? (
                <button
                    type="button"
                    onClick={(e) => {
                        e.stopPropagation();
                        params.onEditDrone(drone);
                    }}
                    className="font-mono font-bold text-[var(--color-accent-hover)] hover:underline text-left truncate max-w-full block focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded-[2px] cursor-pointer"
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
        </div>
    );
}

function DroneAircraftCell({ drone, params }: { drone: Drone; params: DroneColumnParams }) {
    const locale = useLocale() as AppLocale;
    const { modelText, aircraftSubtitle } = resolveDroneRowDisplay(
        drone,
        params.t,
        params.hubMap,
        locale
    );
    return (
        <div className="flex flex-col items-start gap-0.5 min-w-0">
            <span className="text-xs font-semibold text-[var(--color-text-primary)] truncate max-w-full">
                {modelText}
            </span>
            <span className="text-[11px] text-[var(--color-text-muted)] truncate max-w-full">
                {aircraftSubtitle}
            </span>
        </div>
    );
}

function DroneComplianceCell({ drone, params }: { drone: Drone; params: DroneColumnParams }) {
    const locale = useLocale() as AppLocale;
    const { idComplianceStatus, authorityLabel } = resolveDroneRowDisplay(
        drone,
        params.t,
        params.hubMap,
        locale
    );
    return (
        <div className="flex flex-col items-start gap-1 min-w-0">
            <StatusBadge status={idComplianceStatus} />
            {authorityLabel && (
                <span className="text-[11px] font-sans text-[var(--color-text-muted)] truncate max-w-full">
                    {authorityLabel}
                </span>
            )}
        </div>
    );
}

export function buildDroneColumns(params: DroneColumnParams): DataTableColumn<Drone>[] {
    const { t, hubMap, hasActions, getActions } = params;
    const columns: DataTableColumn<Drone>[] = [
        {
            id: "registration",
            header: t("colRegistration"),
            cellClassName: "min-w-[145px] max-w-[190px] whitespace-normal",
            render: (drone) => <DroneRegistrationCell drone={drone} params={params} />,
        },
        {
            id: "aircraft",
            header: t("colAircraft"),
            cellClassName: "min-w-[180px] max-w-[240px] whitespace-normal",
            render: (drone) => <DroneAircraftCell drone={drone} params={params} />,
        },
        {
            id: "homeHub",
            header: t("colHomeHub"),
            mono: true,
            muted: true,
            truncate: true,
            cellClassName: "max-w-[140px]",
            tooltip: (drone) => resolveDroneRowDisplay(drone, t, hubMap, "en").hubTooltip,
            render: (drone) =>
                formatHubName(drone.homeHub, drone.homeHubId, hubMap, t("unassignedHub")),
        },
        {
            id: "status",
            header: t("colStatus"),
            render: (drone) => <StatusBadge status={drone.status ?? DEFAULT_DRONE_STATUS} />,
        },
        {
            id: "specs",
            header: t("colSpecs"),
            cellClassName: "whitespace-nowrap",
            render: (drone) => {
                const payloadPart = formatNullable(drone.maxPayload, (val) => `${val} kg`);
                const batteryWhPart =
                    drone.batteryCapacityWh != null
                        ? `${Math.round(drone.batteryCapacityWh)} Wh`
                        : null;
                const primarySpecs = batteryWhPart
                    ? `${payloadPart} · ${batteryWhPart}`
                    : payloadPart;
                const subParts: string[] = [];
                if (drone.currentBatteryPct != null) {
                    subParts.push(`${Math.round(drone.currentBatteryPct)}%`);
                }
                if (drone.totalFlightHours != null) {
                    subParts.push(`${drone.totalFlightHours.toFixed(1)}h`);
                }
                return (
                    <div className="flex flex-col items-start gap-0.5">
                        <span className="font-mono font-semibold text-xs text-[var(--color-text-primary)] tabular-nums">
                            {primarySpecs}
                        </span>
                        {subParts.length > 0 && (
                            <span className="text-[11px] font-mono text-[var(--color-text-muted)] tabular-nums">
                                {subParts.join(" · ")}
                            </span>
                        )}
                    </div>
                );
            },
        },
        {
            id: "compliance",
            header: t("colCompliance"),
            cellClassName: "min-w-[155px] max-w-[205px] whitespace-normal",
            render: (drone) => <DroneComplianceCell drone={drone} params={params} />,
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
    return <DroneMobileCard drone={drone} params={params} />;
}

function DroneMobileCard({ drone, params }: { drone: Drone; params: DroneColumnParams }) {
    const locale = useLocale() as AppLocale;
    const {
        regText,
        modelText,
        aircraftSubtitle,
        hubText,
        primarySpecs,
        idComplianceStatus,
        authorityLabel,
    } = resolveDroneRowDisplay(drone, params.t, params.hubMap, locale);

    return (
        <div className="px-4 py-3 flex items-start justify-between gap-3 bg-white hover:bg-[var(--color-surface-base)] transition-colors">
            <div className="min-w-0 flex-1 space-y-1">
                <div className="flex flex-wrap items-center gap-2">
                    {params.canEdit ? (
                        <button
                            type="button"
                            onClick={() => params.onEditDrone(drone)}
                            className="min-h-11 inline-flex items-center font-mono text-sm font-bold text-[var(--color-accent-hover)] hover:underline text-left focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded-[2px]"
                        >
                            {regText}
                        </button>
                    ) : (
                        <span className="font-mono text-sm font-bold text-[var(--color-text-primary)]">
                            {regText}
                        </span>
                    )}
                    <StatusBadge status={drone.status ?? DEFAULT_DRONE_STATUS} />
                </div>
                <div className="text-xs text-[var(--color-text-secondary)] truncate">
                    <span className="font-semibold text-[var(--color-text-primary)]">
                        {modelText}
                    </span>{" "}
                    · {aircraftSubtitle}
                </div>
                <div className="flex flex-wrap items-center gap-x-2.5 gap-y-1 text-xs text-[var(--color-text-muted)]">
                    <span className="font-mono">{hubText}</span>
                    <span>·</span>
                    <span className="font-mono tabular-nums">{primarySpecs}</span>
                </div>
                <div className="flex flex-wrap items-center gap-x-2 gap-y-0.5 pt-0.5">
                    <StatusBadge status={idComplianceStatus} />
                    {authorityLabel && (
                        <span className="text-[11px] text-[var(--color-text-muted)]">
                            · {authorityLabel}
                        </span>
                    )}
                </div>
            </div>
            {params.hasActions && <ActionMenu items={params.getActions(drone)} />}
        </div>
    );
}
