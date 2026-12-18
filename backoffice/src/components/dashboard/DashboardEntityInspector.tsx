import { useLocale, useTranslations } from "next-intl";
import Link from "next/link";
import { MapInspector } from "@/components/map";
import { StatusBadge } from "@/components/ui";
import { useEntityCodeMap } from "@/hooks";
import { formatStatusFallback, translateStatusLabel, type AppLocale } from "@/i18n";
import { formatAltitude, formatCoordinates, formatDistance } from "@/utils";
import {
    ACTIVE_HUB_STATUS,
    DEFAULT_FLIGHT_STATUS,
    type AirspaceZone,
    type Flight,
    type Hub,
    type TelemetryRecord,
} from "@/types";

export type InspectedDashboardEntity =
    | { kind: "flight"; flight: Flight; telemetry?: TelemetryRecord }
    | { kind: "hub"; hub: Hub }
    | { kind: "zone"; zone: AirspaceZone };

interface DashboardEntityInspectorProps {
    entity: InspectedDashboardEntity;
    onClose: () => void;
}

export function DashboardEntityInspector({ entity, onClose }: DashboardEntityInspectorProps) {
    const locale = useLocale() as AppLocale;
    const tDash = useTranslations("dashboard");
    const tCtrl = useTranslations("controlCenter");
    const tHubs = useTranslations("hubs.map");
    const tAlerts = useTranslations("alerts");
    const tCommon = useTranslations("common");
    const tAirspace = useTranslations("airspace.table");
    const entityMap = useEntityCodeMap();

    if (entity.kind === "flight") {
        const { flight, telemetry } = entity;
        const altM = telemetry?.altitudeAgl ?? telemetry?.altitude ?? flight.cruisingAltitudeM;
        const speedMs = telemetry?.speed;
        const batteryPct = telemetry?.batteryPercentage;
        const depCode = flight.departureHubId ? entityMap.get(flight.departureHubId) : undefined;
        const arrCode = flight.arrivalHubId ? entityMap.get(flight.arrivalHubId) : undefined;
        const routeHint = depCode && arrCode ? `${depCode} -> ${arrCode}` : undefined;
        return (
            <MapInspector
                code={flight.flightNumber || flight.id.slice(0, 8).toUpperCase()}
                title={
                    flight.notes ||
                    routeHint ||
                    (flight.flightNumber ? flight.flightNumber : tDash("unnumberedFlight"))
                }
                badge={<StatusBadge status={flight.status ?? DEFAULT_FLIGHT_STATUS} tone="dark" />}
                metaItems={[
                    {
                        label: tCtrl("altitudeAgl"),
                        value: altM != null ? `${Math.round(altM)} m` : "--",
                    },
                    {
                        label: tCtrl("groundSpeed"),
                        value: speedMs != null ? `${speedMs.toFixed(1)} m/s` : "--",
                    },
                    {
                        label: tCtrl("batteryPack"),
                        value: batteryPct != null ? `${Math.round(batteryPct)}%` : "--",
                    },
                ]}
                actions={
                    <Link
                        href={`/dashboard/flights/${flight.id}/cockpit`}
                        className="inline-flex items-center min-h-11 lg:min-h-0 lg:h-7 px-2.5 chamfer-border-xs [--chamfer-border:#64748b] [--chamfer-bg:#334155] hover:[--chamfer-bg:#475569] text-[11px] font-medium text-slate-100 no-underline transition-colors"
                    >
                        {tAlerts("viewFlight")}
                    </Link>
                }
                onClose={onClose}
            />
        );
    }

    if (entity.kind === "hub") {
        const { hub } = entity;
        return (
            <MapInspector
                code={hub.code}
                title={hub.name}
                badge={<StatusBadge status={hub.status ?? ACTIVE_HUB_STATUS} tone="dark" />}
                metaItems={[
                    {
                        label: tHubs("metaLocation"),
                        value: formatCoordinates(hub.location),
                        subValue: `${formatAltitude(hub.altitudeMsl)} MSL`,
                    },
                    {
                        label: tHubs("metaAirspace"),
                        value: formatDistance(hub.airspaceRadius),
                    },
                ]}
                actions={
                    <Link
                        href="/dashboard/hubs"
                        className="inline-flex items-center min-h-11 lg:min-h-0 lg:h-7 px-2.5 chamfer-border-xs [--chamfer-border:#64748b] [--chamfer-bg:#334155] hover:[--chamfer-bg:#475569] text-[11px] font-medium text-slate-100 no-underline transition-colors"
                    >
                        {tCommon("viewAll")}
                    </Link>
                }
                onClose={onClose}
            />
        );
    }

    const { zone } = entity;
    const zoneCodeLabel =
        zone.code ||
        (zone.zoneType
            ? (translateStatusLabel(zone.zoneType, locale) ?? formatStatusFallback(zone.zoneType))
            : undefined);
    const restrictionLabel = zone.restriction
        ? (translateStatusLabel(zone.restriction, locale) ?? formatStatusFallback(zone.restriction))
        : "--";

    return (
        <MapInspector
            code={zoneCodeLabel}
            title={zone.name}
            badge={<StatusBadge status={zone.status ?? "active"} tone="dark" />}
            metaItems={[
                {
                    label: tCtrl("altitudeAgl"),
                    value: `${zone.altitudeFloor ?? 0}–${zone.altitudeCeiling ?? 0} m`,
                },
                {
                    label: tAirspace("restriction"),
                    value: restrictionLabel,
                },
            ]}
            actions={
                <Link
                    href={`/dashboard/airspace/${zone.id}`}
                    className="inline-flex items-center min-h-11 lg:min-h-0 lg:h-7 px-2.5 chamfer-border-xs [--chamfer-border:#64748b] [--chamfer-bg:#334155] hover:[--chamfer-bg:#475569] text-[11px] font-medium text-slate-100 no-underline transition-colors"
                >
                    {tCommon("edit")}
                </Link>
            }
            onClose={onClose}
        />
    );
}
