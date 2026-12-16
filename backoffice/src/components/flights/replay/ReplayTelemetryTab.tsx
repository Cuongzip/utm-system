import { useLocale, useTranslations } from "next-intl";
import { Compass, Gauge } from "lucide-react";
import { getCardinalDirectionLabel } from "../routeProgressUtils";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { formatAltitude, formatTime } from "@/utils";
import {
    DEFAULT_FLIGHT_STATUS,
    type Drone,
    type Flight,
    type FlightConformance,
    type Hub,
    type TelemetryRecord,
} from "@/types";
import type { ReplayDebriefMetrics } from "./useFlightReplayDossierData";
import { ReplayDebriefSummaryCard } from "./ReplayDebriefSummaryCard";
import { ReplayPowerGnssCards } from "./ReplayPowerGnssCards";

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
    const altMsl = activeRecord?.altitude ?? null;
    const altAgl = activeRecord?.altitudeAgl ?? altMsl;
    const speedMs = activeRecord?.speed ?? null;
    const speedKmh = speedMs != null ? Math.round(speedMs * 3.6) : null;
    const vertSpeed = activeRecord?.verticalSpeed ?? null;
    const heading = activeRecord?.heading != null ? Math.round(activeRecord.heading) : null;
    const pitch = activeRecord?.pitch ?? null;
    const roll = activeRecord?.roll ?? null;
    const modeDisplay = activeRecord?.flightMode
        ? activeRecord.flightMode.replace(/_/g, " ").toUpperCase()
        : (translateStatusLabel(flightStatus, locale) ?? flightStatus.toUpperCase());

    return (
        <>
            <ReplayDebriefSummaryCard
                flight={flight}
                departureHub={departureHub}
                arrivalHub={arrivalHub}
                conformance={conformance}
                debriefMetrics={debriefMetrics}
            />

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
                                        ? { transform: `rotate(${heading}deg)` }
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

            <ReplayPowerGnssCards drone={drone} activeRecord={activeRecord} />
        </>
    );
}
