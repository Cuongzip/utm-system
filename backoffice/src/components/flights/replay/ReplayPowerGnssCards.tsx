import { useLocale, useTranslations } from "next-intl";
import { BatteryCharging, Satellite } from "lucide-react";
import { StatusBadge } from "@/components/ui";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { formatCoordinates, formatRemoteIdAccuracy } from "@/utils";
import { DRONE_PHYSICS_DEFAULTS, type Drone, type TelemetryRecord } from "@/types";

interface ReplayPowerGnssCardsProps {
    drone: Drone | null;
    activeRecord: TelemetryRecord | null;
}

export function ReplayPowerGnssCards({ drone, activeRecord }: ReplayPowerGnssCardsProps) {
    const td = useTranslations("flights.deck");
    const locale = useLocale() as AppLocale;

    const accuracySummary = formatRemoteIdAccuracy(
        activeRecord?.horizontalAccuracy,
        activeRecord?.verticalAccuracy,
        activeRecord?.speedAccuracy
    );
    const heightRefLabel = activeRecord?.heightReference
        ? (translateStatusLabel(activeRecord.heightReference, locale) ??
          activeRecord.heightReference)
        : null;
    const hasOperatorCoords =
        activeRecord?.operatorLocation?.latitude != null &&
        activeRecord?.operatorLocation?.longitude != null;
    const hasRemoteIdDetails = Boolean(
        activeRecord?.operationalStatus || accuracySummary || heightRefLabel || hasOperatorCoords
    );

    const speedMs = activeRecord?.speed ?? null;
    const batteryPct = activeRecord?.batteryPercentage ?? null;
    const batteryVoltage = activeRecord?.batteryVoltage ?? null;
    const batteryTemp = activeRecord?.batteryTemperature ?? null;
    const powerDrawW =
        activeRecord?.batteryDischargeRate ??
        (speedMs != null && speedMs > 1
            ? (drone?.cruisePowerW ?? DRONE_PHYSICS_DEFAULTS.cruisePowerW)
            : null);

    return (
        <>
            <section className="rounded-md border border-slate-200 bg-white overflow-hidden font-sans">
                <div className="px-3 py-1.5 border-b border-slate-200 bg-slate-50/80 flex items-center gap-1.5 text-[11px] font-bold uppercase text-slate-800">
                    <BatteryCharging
                        aria-hidden="true"
                        className="w-3.5 h-3.5 text-[var(--color-text-muted)]"
                    />
                    <span>{td("powerPropulsion")}</span>
                </div>
                <div className="grid grid-cols-4 divide-x divide-slate-200 text-center py-2">
                    <div>
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("soc")}
                        </div>
                        <div className="font-mono text-xs font-bold text-slate-900 tabular-nums mt-0.5">
                            {batteryPct != null ? `${Math.round(batteryPct)}%` : "--"}
                        </div>
                    </div>
                    <div>
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("voltage")}
                        </div>
                        <div className="font-mono text-xs font-bold text-slate-900 tabular-nums mt-0.5">
                            {batteryVoltage != null ? `${batteryVoltage.toFixed(1)}V` : "--"}
                        </div>
                    </div>
                    <div>
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("temp")}
                        </div>
                        <div className="font-mono text-xs font-bold text-slate-900 tabular-nums mt-0.5">
                            {batteryTemp != null ? `${batteryTemp.toFixed(0)}°C` : "--"}
                        </div>
                    </div>
                    <div>
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("load")}
                        </div>
                        <div className="font-mono text-xs font-bold text-slate-900 tabular-nums mt-0.5">
                            {powerDrawW != null ? `${Math.round(powerDrawW)}W` : "--"}
                        </div>
                    </div>
                </div>
            </section>

            <section className="rounded-md border border-slate-200 bg-white overflow-hidden font-sans text-[11px]">
                <div className="px-3 py-1.5 border-b border-slate-200 bg-slate-50/80 flex items-center justify-between gap-2">
                    <span className="inline-flex items-center gap-1.5 font-bold uppercase text-slate-800">
                        <Satellite
                            aria-hidden="true"
                            className="w-3.5 h-3.5 text-[var(--color-text-muted)]"
                        />
                        <span>{td("gnssSignalTitle")}</span>
                    </span>
                    <span className="font-mono text-slate-600 tabular-nums">
                        {activeRecord?.latitude != null && activeRecord?.longitude != null
                            ? formatCoordinates({
                                  latitude: activeRecord.latitude,
                                  longitude: activeRecord.longitude,
                              })
                            : "--"}
                    </span>
                </div>
                <div className="grid grid-cols-3 divide-x divide-slate-200 text-center py-2">
                    <div>
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            RSSI
                        </div>
                        <div className="font-mono text-xs font-bold text-slate-900 tabular-nums mt-0.5">
                            {activeRecord?.signalStrength != null
                                ? `${Math.round(activeRecord.signalStrength)}%`
                                : "--"}
                        </div>
                    </div>
                    <div>
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            GNSS SATS
                        </div>
                        <div className="font-mono text-xs font-bold text-slate-900 tabular-nums mt-0.5">
                            {activeRecord?.gpsSatellites ?? "--"}
                        </div>
                    </div>
                    <div>
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            HDOP
                        </div>
                        <div className="font-mono text-xs font-bold text-slate-900 tabular-nums mt-0.5">
                            {activeRecord?.gpsHdop != null ? activeRecord.gpsHdop.toFixed(1) : "--"}
                        </div>
                    </div>
                </div>
                {hasRemoteIdDetails && (
                    <div className="border-t border-slate-200 px-3 py-2 space-y-1 text-[10px] font-sans text-slate-700">
                        <div className="flex items-center justify-between gap-2">
                            <span className="font-semibold text-slate-600">
                                {td("remoteIdTitle")}
                            </span>
                            <div className="flex items-center gap-2 shrink-0">
                                {activeRecord?.operationalStatus && (
                                    <StatusBadge status={activeRecord.operationalStatus} />
                                )}
                                {heightRefLabel && (
                                    <span className="text-slate-600">{heightRefLabel}</span>
                                )}
                            </div>
                        </div>
                        {accuracySummary && (
                            <div className="flex items-center justify-between gap-2 tabular-nums">
                                <span className="text-slate-600 shrink-0">
                                    {td("accuracyLabel")}
                                </span>
                                <span
                                    className="font-mono font-semibold text-slate-900 truncate"
                                    title={accuracySummary}
                                >
                                    {accuracySummary}
                                </span>
                            </div>
                        )}
                        {hasOperatorCoords && activeRecord?.operatorLocation && (
                            <div className="flex items-center justify-between gap-2 tabular-nums">
                                <span className="text-slate-600 shrink-0">
                                    {td("operatorPosLabel")}
                                </span>
                                <span className="font-mono text-slate-900 truncate">
                                    {formatCoordinates({
                                        latitude: activeRecord.operatorLocation.latitude!,
                                        longitude: activeRecord.operatorLocation.longitude!,
                                    })}
                                </span>
                            </div>
                        )}
                    </div>
                )}
            </section>
        </>
    );
}
