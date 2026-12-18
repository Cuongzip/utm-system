import { useState, useMemo } from "react";
import Link from "next/link";
import { useLocale, useTranslations } from "next-intl";
import { Compass } from "lucide-react";
import { ChamferCard, StatusBadge, Tooltip } from "@/components/ui";
import { isTelemetryFresh, useFlightConformance } from "@/hooks";
import { formatCoordinates } from "@/utils";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { FlightSelectorPopover } from "./FlightSelectorPopover";
import {
    ACTIVE_FLIGHT_STATUSES,
    CONFORMANCE_STATUS,
    DEFAULT_FLIGHT_STATUS,
    FLIGHT_STATUS,
    type Drone,
    type Flight,
    type TelemetryRecord,
} from "@/types";

interface LiveTelemetryProps {
    telemetry: TelemetryRecord | null;
    flight: Flight | null;
    flights: Flight[];
    drones?: Drone[];
    selectedFlightId: string | null;
    onSelectFlight: (flightId: string) => void;
    telemetryMap: Record<string, TelemetryRecord>;
}

function getCardinalDirection(deg: number): string {
    const dirs = ["N", "NE", "E", "SE", "S", "SW", "W", "NW"];
    const normalized = ((deg % 360) + 360) % 360;
    return dirs[Math.round(normalized / 45) % 8];
}

export function LiveTelemetry({
    telemetry,
    flight,
    flights = [],
    drones = [],
    selectedFlightId,
    onSelectFlight,
    telemetryMap = {},
}: LiveTelemetryProps) {
    const t = useTranslations("controlCenter");
    const locale = useLocale() as AppLocale;
    const [isFlightListOpen, setIsFlightListOpen] = useState(false);
    const { data: conformance } = useFlightConformance(flight?.id, Boolean(flight?.id));

    const droneRegMap = useMemo(() => {
        const map = new Map<string, string>();
        for (const d of drones) {
            if (d.id) {
                map.set(d.id, d.registrationNumber || d.model || "UAV");
            }
        }
        return map;
    }, [drones]);

    const isAirborne = Boolean(flight?.status && ACTIVE_FLIGHT_STATUSES.includes(flight.status));
    const isFresh = isAirborne && isTelemetryFresh(telemetry);
    const linkBadgeStatus = isFresh
        ? "live"
        : flight?.status === FLIGHT_STATUS.AUTHORIZED
          ? "standby"
          : "offline";
    const effectiveAlt = telemetry?.altitudeAgl ?? telemetry?.altitude;
    const altitudeMeters = effectiveAlt != null ? Math.round(effectiveAlt) : null;
    const speedKmh = telemetry?.speed != null ? Math.round(telemetry.speed * 3.6) : null;
    const batteryPercent =
        telemetry?.batteryPercentage != null ? Math.round(telemetry.batteryPercentage) : null;
    const headingDegrees = telemetry?.heading != null ? Math.round(telemetry.heading) : null;
    const hasAlert = batteryPercent != null && batteryPercent < 20;

    const activeDroneId = telemetry?.droneId || flight?.droneId;
    const droneRegistration = activeDroneId
        ? droneRegMap.get(activeDroneId) || t("assignedUav")
        : "--";
    const uavId =
        flight?.flightNumber ||
        (activeDroneId ? droneRegistration : translateStatusLabel("standby", locale) || "STANDBY");

    const rawStatus = flight?.status ?? DEFAULT_FLIGHT_STATUS;
    const autopilotMode =
        isFresh && telemetry?.flightMode
            ? telemetry.flightMode.replace(/_/g, " ").toUpperCase()
            : null;
    const flightModeLabel =
        autopilotMode ??
        translateStatusLabel(rawStatus, locale) ??
        rawStatus.replace(/_/g, " ").toUpperCase();
    const conformanceState =
        conformance?.status ?? flight?.conformanceStatus ?? CONFORMANCE_STATUS.UNKNOWN;
    const corridorTooltip =
        conformance?.crossTrackErrorM != null || conformance?.verticalErrorM != null
            ? conformance?.conformanceRatePct != null
                ? t("corridorTooltipWithSla", {
                      lat: Math.round(conformance.crossTrackErrorM ?? 0),
                      vert: Math.round(conformance.verticalErrorM ?? 0),
                      rate: conformance.conformanceRatePct.toFixed(1),
                  })
                : t("corridorTooltip", {
                      lat: Math.round(conformance.crossTrackErrorM ?? 0),
                      vert: Math.round(conformance.verticalErrorM ?? 0),
                  })
            : undefined;

    const positionStr =
        telemetry?.latitude != null && telemetry?.longitude != null
            ? formatCoordinates({ latitude: telemetry.latitude, longitude: telemetry.longitude })
            : t("awaitingFix");

    const batteryColorClass =
        batteryPercent == null
            ? "text-[var(--color-text-muted)]"
            : batteryPercent < 20
              ? "text-[var(--color-status-alert-text)]"
              : batteryPercent <= 40
                ? "text-[var(--color-status-connecting-text)]"
                : "text-[var(--color-text-primary)]";

    const batteryBarClass =
        batteryPercent == null
            ? "bg-slate-200"
            : batteryPercent < 20
              ? "bg-[var(--color-status-alert-text)]"
              : batteryPercent <= 40
                ? "bg-[var(--color-status-connecting-text)]"
                : "bg-[var(--color-accent)]";

    return (
        <ChamferCard size="lg" className="lg:h-[520px]">
            <div className="p-5 flex flex-col justify-between h-full gap-5">
                <div className="flex flex-col gap-4">
                    <div className="flex items-center justify-between gap-2 pb-3.5 border-b border-[var(--color-border-subtle)]">
                        <h2 className="text-[13px] font-sans font-semibold text-[var(--color-text-primary)]">
                            {t("liveTelemetry")}
                        </h2>
                        <div className="flex items-center gap-2.5">
                            {flight?.id && (
                                <Link
                                    href={`/dashboard/flights/${flight.id}/cockpit`}
                                    className="inline-flex items-center h-8 px-2.5 chamfer-border-xs [--chamfer-bg:#ffffff] hover:[--chamfer-bg:var(--color-surface-card)] hover:[--chamfer-border:var(--color-border-dark)] text-xs font-sans font-semibold text-[var(--color-accent-hover)] transition-colors no-underline whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                                >
                                    <span>{t("openFlightDeck")}</span>
                                </Link>
                            )}
                            <StatusBadge status={linkBadgeStatus} />
                        </div>
                    </div>

                    <FlightSelectorPopover
                        isOpen={isFlightListOpen}
                        onOpenChange={setIsFlightListOpen}
                        flight={flight}
                        flights={flights}
                        droneRegMap={droneRegMap}
                        selectedFlightId={selectedFlightId}
                        onSelectFlight={onSelectFlight}
                        telemetryMap={telemetryMap}
                        hasAlert={hasAlert}
                        droneRegistration={droneRegistration}
                        uavId={uavId}
                    />
                </div>

                <div className="-mx-5 px-5 border-y border-[var(--color-border-subtle)] flex-1 flex flex-col justify-around divide-y divide-[var(--color-border-subtle)]">
                    <div className="grid grid-cols-2 divide-x divide-[var(--color-border-subtle)] py-3.5">
                        <div className="pr-5 flex flex-col justify-between min-h-[96px]">
                            <span className="text-xs font-sans text-[var(--color-text-muted)]">
                                {t("altitudeAgl")}
                            </span>
                            <div>
                                <div className="font-mono text-2xl font-bold text-[var(--color-text-primary)] tabular-nums leading-tight">
                                    {altitudeMeters != null ? `${altitudeMeters} m` : "--"}
                                </div>
                                <div className="text-[11px] font-mono text-[var(--color-text-muted)] mt-1">
                                    {flight?.maxAltitudeM != null
                                        ? t("ceilingM", { alt: Math.round(flight.maxAltitudeM) })
                                        : t("barometricGnss")}
                                </div>
                            </div>
                        </div>

                        <div className="pl-5 flex flex-col justify-between min-h-[96px]">
                            <span className="text-xs font-sans text-[var(--color-text-muted)]">
                                {t("groundSpeed")}
                            </span>
                            <div>
                                <div className="font-mono text-2xl font-bold text-[var(--color-text-primary)] tabular-nums leading-tight">
                                    {speedKmh != null ? `${speedKmh} km/h` : "--"}
                                </div>
                                <div className="text-[11px] font-mono text-[var(--color-text-muted)] mt-1">
                                    {telemetry?.speed != null
                                        ? `${telemetry.speed.toFixed(1)} m/s`
                                        : "--"}
                                </div>
                            </div>
                        </div>
                    </div>

                    <div className="grid grid-cols-2 divide-x divide-[var(--color-border-subtle)] py-3.5">
                        <div className="pr-5 flex flex-col justify-between min-h-[96px]">
                            <span className="text-xs font-sans text-[var(--color-text-muted)]">
                                {t("batteryPack")}
                            </span>
                            <div>
                                <div
                                    className={`font-mono text-2xl font-bold tabular-nums leading-tight ${batteryColorClass}`}
                                >
                                    {batteryPercent != null ? `${batteryPercent}%` : "--"}
                                </div>
                                <div className="w-full h-1.5 rounded-full bg-slate-200 overflow-hidden mt-2">
                                    <div
                                        className={`h-full transition-[width] duration-300 ${batteryBarClass}`}
                                        style={{
                                            width: `${Math.min(100, Math.max(0, batteryPercent ?? 0))}%`,
                                        }}
                                    />
                                </div>
                            </div>
                        </div>

                        <div className="pl-5 flex flex-col justify-between min-h-[96px]">
                            <div className="flex items-center justify-between gap-1">
                                <span className="text-xs font-sans text-[var(--color-text-muted)]">
                                    {t("heading")}
                                </span>
                                {headingDegrees != null && (
                                    <Compass
                                        className="w-3.5 h-3.5 text-[var(--color-text-muted)] transition-transform duration-300"
                                        style={{ transform: `rotate(${headingDegrees}deg)` }}
                                        aria-hidden="true"
                                    />
                                )}
                            </div>
                            <div>
                                <div className="font-mono text-2xl font-bold text-[var(--color-text-primary)] tabular-nums leading-tight">
                                    {headingDegrees != null ? `${headingDegrees}°` : "--"}
                                </div>
                                <div className="text-[11px] font-mono text-[var(--color-text-muted)] mt-1">
                                    {headingDegrees != null
                                        ? t("courseDir", {
                                              dir: getCardinalDirection(headingDegrees),
                                          })
                                        : "--"}
                                </div>
                            </div>
                        </div>
                    </div>
                </div>

                <div className="flex items-center justify-between gap-3 text-xs font-mono">
                    <div className="min-w-0">
                        <span className="text-xs font-sans text-[var(--color-text-muted)] block">
                            {t("mode")}
                        </span>
                        <span
                            className="text-xs font-sans font-semibold text-slate-900 block mt-1 truncate"
                            title={flightModeLabel}
                        >
                            {flightModeLabel}
                        </span>
                    </div>
                    <div
                        className="h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                        aria-hidden="true"
                    />
                    <div className="min-w-0">
                        <span className="text-xs font-sans text-[var(--color-text-muted)] block">
                            {t("corridor")}
                        </span>
                        <div className="mt-1 flex items-center h-[18px]">
                            <Tooltip content={corridorTooltip} side="top">
                                <span>
                                    <StatusBadge status={conformanceState} />
                                </span>
                            </Tooltip>
                        </div>
                    </div>
                    <div
                        className="h-7 w-px bg-[var(--color-border-subtle)] shrink-0"
                        aria-hidden="true"
                    />
                    <div className="min-w-0 text-right">
                        <span className="text-xs font-sans text-[var(--color-text-muted)] block">
                            {t("position")}
                        </span>
                        <span
                            className="text-xs text-slate-800 font-semibold block mt-1 truncate tabular-nums"
                            title={positionStr}
                        >
                            {positionStr}
                        </span>
                    </div>
                </div>
            </div>
        </ChamferCard>
    );
}
