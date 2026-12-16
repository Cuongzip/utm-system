import { useTranslations } from "next-intl";
import { StatusBadge } from "@/components/ui";
import { formatDistance } from "@/utils";
import { CONFORMANCE_STATUS, type Flight, type FlightConformance, type Hub } from "@/types";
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

interface ReplayDebriefSummaryCardProps {
    flight: Flight;
    departureHub: Hub | null;
    arrivalHub: Hub | null;
    conformance: FlightConformance | null | undefined;
    debriefMetrics: ReplayDebriefMetrics;
}

export function ReplayDebriefSummaryCard({
    flight,
    departureHub,
    arrivalHub,
    conformance,
    debriefMetrics,
}: ReplayDebriefSummaryCardProps) {
    const td = useTranslations("flights.deck");
    const conformanceStatus =
        conformance?.status ?? flight.conformanceStatus ?? CONFORMANCE_STATUS.UNKNOWN;
    const xteM = conformance?.crossTrackErrorM ?? 0;
    const corridorM = conformance?.corridorRadiusM ?? flight.corridorRadiusM ?? 15;
    const vertErrM = conformance?.verticalErrorM ?? 0;
    const vertBufM = conformance?.altitudeBufferM ?? flight.altitudeBufferM ?? 10;
    const depCode = departureHub?.code || departureHub?.name || "--";
    const arrCode = arrivalHub?.code || arrivalHub?.name || "--";
    const fullRouteTooltip = `${departureHub?.name || depCode} → ${arrivalHub?.name || arrCode}`;

    return (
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
    );
}
