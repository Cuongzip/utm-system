"use client";

import { useLocale, useTranslations } from "next-intl";
import { BatteryCharging, Compass, Gauge, Satellite } from "lucide-react";
import { StatusBadge } from "@/components/ui";
import { getCardinalDirectionLabel } from "../routeProgressUtils";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import {
    formatAltitude,
    formatCoordinates,
    formatDistance,
    formatRemoteIdAccuracy,
    formatTime,
} from "@/utils";
import {
    CONFORMANCE_STATUS,
    DEFAULT_FLIGHT_STATUS,
    DRONE_PHYSICS_DEFAULTS,
    type Drone,
    type Flight,
    type FlightConformance,
    type Hub,
    type TelemetryRecord,
} from "@/types";
import type { ReplayDebriefMetrics } from "./useFlightReplayDossierData";

function formatDurationSeconds(sec: number): string {
    const total = Math.max(0, Math.round(sec));
    const h = Math.floor(total / 3600);
    const m = Math.floor((total % 3600) / 60);
    const s = total % 60;
    if (h > 0) return `${h}h ${String(m).padStart(2, "0")}m`;
    if (m > 0) return `${String(m).padStart(2, "0")}m ${String(s).padStart(2, "0")}s`;
    return `${s}s`;
}

interface ReplayTelemetryTabProps {
    flight: Flight;
    drone: Drone | null;
    departureHub: Hub | null;
    arrivalHub: Hub | null;
    conformance: FlightConformance | null | undefined;
    activeRecord: TelemetryRecord | null;
    debriefMetrics: ReplayDebriefMetrics;
}

export function ReplayTelemetryTab({
    flight,
    drone,
    departureHub,
    arrivalHub,
    conformance,
    activeRecord,
    debriefMetrics,
}: ReplayTelemetryTabProps) {
    const td = useTranslations("flights.deck");
    const tCtrl = useTranslations("controlCenter");
    const locale = useLocale() as AppLocale;

    const flightStatus = flight.status ?? DEFAULT_FLIGHT_STATUS;
    const conformanceStatus =
        conformance?.status ?? flight.conformanceStatus ?? CONFORMANCE_STATUS.UNKNOWN;
    const xteM = conformance?.crossTrackErrorM ?? 0;
    const corridorM = conformance?.corridorRadiusM ?? flight.corridorRadiusM ?? 15;
    const vertErrM = conformance?.verticalErrorM ?? 0;
    const vertBufM = conformance?.altitudeBufferM ?? flight.altitudeBufferM ?? 10;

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

    const altMsl = activeRecord?.altitude ?? null;
    const altAgl = activeRecord?.altitudeAgl ?? altMsl;
    const speedMs = activeRecord?.speed ?? null;
    const speedKmh = speedMs != null ? Math.round(speedMs * 3.6) : null;
    const vertSpeed = activeRecord?.verticalSpeed ?? null;
    const heading = activeRecord?.heading != null ? Math.round(activeRecord.heading) : null;
    const pitch = activeRecord?.pitch ?? null;
    const roll = activeRecord?.roll ?? null;
    const batteryPct = activeRecord?.batteryPercentage ?? null;
    const batteryVoltage = activeRecord?.batteryVoltage ?? null;
    const batteryTemp = activeRecord?.batteryTemperature ?? null;
    const powerDrawW =
        activeRecord?.batteryDischargeRate ??
        (speedMs != null && speedMs > 1
            ? (drone?.cruisePowerW ?? DRONE_PHYSICS_DEFAULTS.cruisePowerW)
            : null);

    const modeDisplay = activeRecord?.flightMode
        ? activeRecord.flightMode.replace(/_/g, " ").toUpperCase()
        : (translateStatusLabel(flightStatus, locale) ?? flightStatus.toUpperCase());

    const depCode = departureHub?.code || departureHub?.name || "--";
    const arrCode = arrivalHub?.code || arrivalHub?.name || "--";
    const fullRouteTooltip = `${departureHub?.name || depCode} → ${arrivalHub?.name || arrCode}`;

    return (
        <>
            <section className="rounded-md border border-slate-200 bg-white overflow-hidden">
                <div className="px-3 py-2 border-b border-slate-200 bg-slate-50/80 flex items-center justify-between gap-2">
                    <span className="font-sans text-[11px] font-semibold tracking-wide text-slate-800 truncate">
                        {td("flightSummaryTitle")}
                    </span>
                    <StatusBadge status={conformanceStatus} />
                </div>
                <div className="grid grid-cols-2 gap-px bg-slate-200 text-[11px] font-sans">
                    <div className="bg-white px-3 py-2" title={fullRouteTooltip}>
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("debriefRoute")}
                        </div>
                        <div className="font-mono font-bold text-slate-900 truncate mt-0.5">
                            {depCode} → {arrCode}
                        </div>
                    </div>

                    <div className="bg-white px-3 py-2">
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("debriefDuration")}
                        </div>
                        <div className="font-mono font-bold text-slate-900 tabular-nums mt-0.5">
                            {debriefMetrics.durationSec != null
                                ? formatDurationSeconds(debriefMetrics.durationSec)
                                : "--"}
                        </div>
                    </div>

                    <div className="bg-white px-3 py-2">
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("debriefDistance")}
                        </div>
                        <div className="font-mono font-bold text-slate-900 tabular-nums mt-0.5">
                            {debriefMetrics.trackDistM != null
                                ? formatDistance(debriefMetrics.trackDistM)
                                : "--"}
                        </div>
                    </div>

                    <div className="bg-white px-3 py-2">
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("debriefPeakAltSpeed")}
                        </div>
                        <div className="font-mono font-bold text-slate-900 tabular-nums truncate mt-0.5">
                            {debriefMetrics.peakAltM != null
                                ? `${Math.round(debriefMetrics.peakAltM)}m`
                                : "--"}
                            {" · "}
                            {debriefMetrics.maxSpeedKmh != null
                                ? `${debriefMetrics.maxSpeedKmh} km/h`
                                : "--"}
                        </div>
                    </div>

                    <div className="bg-white px-3 py-2">
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("debriefBatteryDelta")}
                        </div>
                        <div className="font-mono font-bold text-slate-900 tabular-nums truncate mt-0.5">
                            {debriefMetrics.startSoc != null && debriefMetrics.endSoc != null
                                ? `${Math.round(debriefMetrics.startSoc)}% → ${Math.round(debriefMetrics.endSoc)}%`
                                : "--"}
                        </div>
                    </div>

                    <div className="bg-white px-3 py-2">
                        <div className="text-[10px] font-mono text-[var(--color-text-muted)] uppercase">
                            4D XTE / ΔAlt
                        </div>
                        <div className="font-mono font-bold text-slate-900 tabular-nums truncate mt-0.5">
                            {xteM.toFixed(1)}/{Math.round(corridorM)}m · {vertErrM.toFixed(1)}/
                            {Math.round(vertBufM)}m
                        </div>
                    </div>

                    <div className="bg-white px-3 py-2">
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("debriefConformanceSla")}
                        </div>
                        <div className="font-bold text-slate-900 tabular-nums truncate mt-0.5">
                            {conformance?.conformanceRatePct != null ? (
                                <>
                                    <span className="font-mono">
                                        {conformance.conformanceRatePct.toFixed(1)}%
                                    </span>
                                    {" · "}
                                    <span>
                                        {td("excursionsShort", {
                                            count: conformance.excursionCount ?? 0,
                                        })}
                                    </span>
                                </>
                            ) : (
                                <span className="font-mono">--</span>
                            )}
                        </div>
                    </div>

                    <div className="bg-white px-3 py-2">
                        <div className="text-[10px] text-[var(--color-text-muted)] uppercase">
                            {td("debriefRidSync")}
                        </div>
                        <div className="font-bold text-slate-900 tabular-nums mt-0.5 flex items-center gap-1.5 flex-wrap">
                            {conformance?.operationalStatus ? (
                                <StatusBadge status={conformance.operationalStatus} />
                            ) : (
                                <span className="font-mono">--</span>
                            )}
                            {conformance?.lastTimeSyncDriftS != null && (
                                <span className="font-mono text-[10px] font-normal text-slate-600">
                                    ±{conformance.lastTimeSyncDriftS.toFixed(2)}s
                                </span>
                            )}
                        </div>
                    </div>
                </div>
            </section>

            <section className="space-y-2">
                <div className="flex items-center justify-between text-[11px]">
                    <span className="font-sans font-semibold tracking-wide text-slate-800">
                        {td("frameSnapshotTitle")}
                    </span>
                    <span className="font-mono text-[var(--color-text-muted)] tabular-nums">
                        {activeRecord?.timestamp ? formatTime(activeRecord.timestamp) : "--"}
                    </span>
                </div>

                <div className="grid grid-cols-2 gap-px bg-slate-200 border border-slate-200 rounded-md overflow-hidden">
                    <div className="bg-white p-2.5 flex flex-col justify-between min-h-[76px]">
                        <span className="text-[10px] font-mono font-bold uppercase tracking-wider text-[var(--color-text-muted)] whitespace-nowrap truncate">
                            {td("altShortLabel")}
                        </span>
                        <div>
                            <div className="font-mono text-lg font-bold text-slate-900 tabular-nums">
                                {altMsl != null ? formatAltitude(Math.round(altMsl)) : "--"}
                            </div>
                            <div className="text-[10px] font-mono text-[var(--color-text-muted)] tabular-nums truncate">
                                {altAgl != null
                                    ? `AGL ${Math.round(altAgl)}m`
                                    : td("planAlt", {
                                          alt: Math.round(flight.cruisingAltitudeM ?? 120),
                                      })}
                            </div>
                        </div>
                    </div>

                    <div className="bg-white p-2.5 flex flex-col justify-between min-h-[76px]">
                        <span className="text-[10px] font-mono font-bold uppercase tracking-wider text-[var(--color-text-muted)] whitespace-nowrap truncate">
                            {tCtrl("groundSpeed")}
                        </span>
                        <div>
                            <div className="font-mono text-lg font-bold text-slate-900 tabular-nums">
                                {speedKmh != null ? `${speedKmh} km/h` : "--"}
                            </div>
                            <div className="text-[10px] font-mono text-[var(--color-text-muted)] tabular-nums">
                                {speedMs != null ? `${speedMs.toFixed(1)} m/s` : "--"}
                            </div>
                        </div>
                    </div>

                    <div className="bg-white p-2.5 flex flex-col justify-between min-h-[76px]">
                        <div className="flex items-center justify-between gap-1">
                            <span className="text-[10px] font-mono font-bold uppercase tracking-wider text-[var(--color-text-muted)] whitespace-nowrap truncate">
                                {td("verticalSpeed")}
                            </span>
                            <Gauge className="w-3.5 h-3.5 text-[var(--color-text-muted)] shrink-0" />
                        </div>
                        <div>
                            <div className="font-mono text-lg font-bold text-slate-900 tabular-nums">
                                {vertSpeed != null
                                    ? `${vertSpeed > 0 ? "+" : ""}${vertSpeed.toFixed(1)} m/s`
                                    : "--"}
                            </div>
                            <div className="text-[10px] font-mono text-[var(--color-text-muted)] truncate">
                                {modeDisplay}
                            </div>
                        </div>
                    </div>

                    <div className="bg-white p-2.5 flex flex-col justify-between min-h-[76px]">
                        <div className="flex items-center justify-between gap-1">
                            <span className="text-[10px] font-mono font-bold uppercase tracking-wider text-[var(--color-text-muted)] whitespace-nowrap truncate">
                                {td("headingShortLabel")}
                            </span>
                            <Compass
                                className="w-3.5 h-3.5 text-[var(--color-text-muted)] shrink-0"
                                style={
                                    heading != null
                                        ? {
                                              transform: `rotate(${heading}deg)`,
                                          }
                                        : undefined
                                }
                            />
                        </div>
                        <div>
                            <div className="font-mono text-lg font-bold text-slate-900 tabular-nums">
                                {heading != null
                                    ? `${String(heading).padStart(3, "0")}° ${getCardinalDirectionLabel(heading)}`
                                    : "--"}
                            </div>
                            <div className="text-[10px] font-mono text-[var(--color-text-muted)] tabular-nums truncate">
                                {pitch != null || roll != null
                                    ? `P ${pitch != null ? `${pitch.toFixed(1)}°` : "0°"} · R ${roll != null ? `${roll.toFixed(1)}°` : "0°"}`
                                    : "P -- · R --"}
                            </div>
                        </div>
                    </div>
                </div>
            </section>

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
