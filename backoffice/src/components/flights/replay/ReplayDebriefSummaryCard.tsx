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
    const depCode = departureHub?.code || departureHub?.name || "--";
    const arrCode = arrivalHub?.code || arrivalHub?.name || "--";
    const fullRouteTooltip = `${departureHub?.name || depCode} → ${arrivalHub?.name || arrCode}`;

    return (
        <section className="space-y-3 font-sans">
            <div className="flex items-center justify-between gap-2">
                <h3 className="text-xs font-bold uppercase tracking-wider text-[var(--color-text-secondary)] truncate">
                    {td("flightSummaryTitle")}
                </h3>
                <StatusBadge status={conformanceStatus} />
            </div>

            <div className="grid grid-cols-2 gap-x-4 py-2.5 border-y border-[var(--color-border-subtle)] text-xs">
                <div
                    className="pr-4 border-r border-[var(--color-border-subtle)] min-w-0"
                    title={fullRouteTooltip}
                >
                    <span className="text-[var(--color-text-muted)] block">
                        {td("debriefRoute")}
                    </span>
                    <span className="font-mono text-[13px] font-bold text-[var(--color-text-primary)] truncate mt-1 block">
                        {depCode} → {arrCode}
                    </span>
                </div>

                <div className="min-w-0">
                    <span className="text-[var(--color-text-muted)] block">
                        {td("debriefDuration")}
                    </span>
                    <span className="font-mono text-[13px] font-bold text-[var(--color-text-primary)] tabular-nums mt-1 block">
                        {debriefMetrics.durationSec != null
                            ? formatDurationSeconds(debriefMetrics.durationSec)
                            : "--"}
                    </span>
                </div>
            </div>

            <dl className="space-y-2 text-xs">
                <div className="flex items-baseline justify-between gap-4">
                    <dt className="text-[var(--color-text-muted)] shrink-0">
                        {td("debriefDistance")}
                    </dt>
                    <dd className="font-mono font-semibold text-[var(--color-text-primary)] tabular-nums text-right">
                        {debriefMetrics.trackDistM != null
                            ? formatDistance(debriefMetrics.trackDistM)
                            : "--"}
                    </dd>
                </div>

                <div className="flex items-baseline justify-between gap-4">
                    <dt className="text-[var(--color-text-muted)] shrink-0">
                        {td("debriefBatteryDelta")}
                    </dt>
                    <dd className="font-mono font-semibold text-[var(--color-text-primary)] tabular-nums text-right">
                        {debriefMetrics.startSoc != null && debriefMetrics.endSoc != null
                            ? `${Math.round(debriefMetrics.startSoc)}% → ${Math.round(debriefMetrics.endSoc)}%`
                            : "--"}
                    </dd>
                </div>
            </dl>
        </section>
    );
}
