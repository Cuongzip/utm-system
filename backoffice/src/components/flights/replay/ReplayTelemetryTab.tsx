import { useLocale, useTranslations } from "next-intl";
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
        <div className="space-y-5">
            <ReplayDebriefSummaryCard
                flight={flight}
                departureHub={departureHub}
                arrivalHub={arrivalHub}
                conformance={conformance}
                debriefMetrics={debriefMetrics}
            />

            <section className="-mx-5 px-5 pt-5 border-t border-[var(--color-border-subtle)] space-y-3">
                <div className="flex items-center justify-between gap-2">
                    <h3 className="font-sans text-xs font-bold uppercase tracking-wider text-[var(--color-text-secondary)]">
                        {td("frameSnapshotTitle")}
                    </h3>
                    <span className="font-mono text-xs text-[var(--color-text-muted)] tabular-nums">
                        {activeRecord?.timestamp ? formatTime(activeRecord.timestamp) : "--"}
                    </span>
                </div>

                <div className="divide-y divide-[var(--color-border-subtle)] border-t border-[var(--color-border-subtle)]">
                    <div className="grid grid-cols-2 divide-x divide-[var(--color-border-subtle)] py-3.5">
                        <div className="pr-4">
                            <span className="text-xs font-sans text-[var(--color-text-muted)] block">
                                {td("altShortLabel")}
                            </span>
                            <div className="font-mono text-xl font-bold text-[var(--color-text-primary)] tabular-nums mt-1">
                                {altMsl != null ? formatAltitude(Math.round(altMsl)) : "--"}
                            </div>
                            <div className="text-[11px] font-mono text-[var(--color-text-muted)] tabular-nums mt-0.5 truncate">
                                {altAgl != null
                                    ? `AGL ${Math.round(altAgl)}m`
                                    : td("planAlt", {
                                          alt: Math.round(flight.cruisingAltitudeM ?? 120),
                                      })}
                            </div>
                        </div>

                        <div className="pl-4">
                            <span className="text-xs font-sans text-[var(--color-text-muted)] block">
                                {tCtrl("groundSpeed")}
                            </span>
                            <div className="font-mono text-xl font-bold text-[var(--color-text-primary)] tabular-nums mt-1">
                                {speedKmh != null ? `${speedKmh} km/h` : "--"}
                            </div>
                            <div className="text-[11px] font-mono text-[var(--color-text-muted)] tabular-nums mt-0.5">
                                {speedMs != null ? `${speedMs.toFixed(1)} m/s` : "--"}
                            </div>
                        </div>
                    </div>

                    <div className="grid grid-cols-2 divide-x divide-[var(--color-border-subtle)] pt-3.5">
                        <div className="pr-4">
                            <span className="text-xs font-sans text-[var(--color-text-muted)] block">
                                {td("verticalSpeed")}
                            </span>
                            <div className="font-mono text-xl font-bold text-[var(--color-text-primary)] tabular-nums mt-1">
                                {vertSpeed != null
                                    ? `${vertSpeed > 0 ? "+" : ""}${vertSpeed.toFixed(1)} m/s`
                                    : "--"}
                            </div>
                            <div className="text-[11px] font-mono text-[var(--color-text-muted)] mt-0.5 truncate">
                                {modeDisplay}
                            </div>
                        </div>

                        <div className="pl-4">
                            <span className="text-xs font-sans text-[var(--color-text-muted)] block">
                                {td("headingShortLabel")}
                            </span>
                            <div className="font-mono text-xl font-bold text-[var(--color-text-primary)] tabular-nums mt-1">
                                {heading != null
                                    ? `${String(heading).padStart(3, "0")}° ${getCardinalDirectionLabel(heading)}`
                                    : "--"}
                            </div>
                            <div className="text-[11px] font-mono text-[var(--color-text-muted)] tabular-nums mt-0.5 truncate">
                                {pitch != null || roll != null
                                    ? `P ${pitch != null ? `${pitch.toFixed(1)}°` : "0°"} · R ${roll != null ? `${roll.toFixed(1)}°` : "0°"}`
                                    : "P -- · R --"}
                            </div>
                        </div>
                    </div>
                </div>
            </section>

            <ReplayPowerGnssCards
                flight={flight}
                drone={drone}
                conformance={conformance}
                debriefMetrics={debriefMetrics}
                activeRecord={activeRecord}
            />
        </div>
    );
}
