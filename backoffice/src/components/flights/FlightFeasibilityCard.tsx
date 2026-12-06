"use client";

import { useMemo } from "react";
import { useTranslations } from "next-intl";
import { StatusBadge } from "@/components/ui";
import { useFlightFeasibility } from "@/hooks";
import { cn } from "@/lib";
import { formatDistance } from "@/utils";
import {
    FEASIBILITY_VERDICT,
    type Drone,
    type FeasibilityResult,
    type FeasibilityVerdict,
} from "@/types";
import { estimateRouteFeasibility, type RouteFeasibilityEstimate } from "./flightUtils";

interface FlightFeasibilityCardProps {
    flightId?: string;
    distanceM: number;
    drone?: Drone | null;
    localEstimate?: RouteFeasibilityEstimate;
    liveResult?: FeasibilityResult;
    windSpeedMs?: number;
    useLiveResult?: boolean;
    overrideReason?: string;
}

export function FlightFeasibilityCard({
    flightId,
    distanceM = 0,
    drone = null,
    localEstimate: passedEstimate,
    liveResult: passedLiveResult,
    windSpeedMs: passedWindSpeedMs,
    useLiveResult = true,
    overrideReason,
}: FlightFeasibilityCardProps) {
    const t = useTranslations("flights.feasibility");
    const shouldFetchInternal =
        useLiveResult && passedLiveResult === undefined && Boolean(flightId) && distanceM > 0;
    const { data: fetchedLiveResult } = useFlightFeasibility(flightId, shouldFetchInternal);
    const activeLiveResult = useLiveResult ? (passedLiveResult ?? fetchedLiveResult) : undefined;

    const computedEstimate = useMemo(() => {
        return (
            passedEstimate ??
            estimateRouteFeasibility(distanceM, drone, { windSpeedMs: passedWindSpeedMs })
        );
    }, [passedEstimate, distanceM, drone, passedWindSpeedMs]);

    if (distanceM <= 0) {
        return null;
    }

    const requiredWh = activeLiveResult?.requiredWh ?? computedEstimate.requiredWh;
    const usableWh = activeLiveResult?.usableWh ?? computedEstimate.usableWh;
    const marginPct = activeLiveResult?.marginPct ?? computedEstimate.marginPct;
    const rawVerdict = activeLiveResult?.verdict;
    const verdict: FeasibilityVerdict =
        rawVerdict === FEASIBILITY_VERDICT.GO || rawLiveVerdictIsMarginalOrNoGo(rawVerdict)
            ? rawVerdict
            : computedEstimate.verdict;
    const estimatedDurationMin = computedEstimate.estimatedDurationMin;
    const windSpeedMs = activeLiveResult?.windUsed?.speedMs ?? passedWindSpeedMs;

    const energyPct = usableWh > 0 ? Math.min(100, Math.round((requiredWh / usableWh) * 100)) : 100;
    const trimmedOverride = overrideReason?.trim();

    const barColorClass =
        verdict === FEASIBILITY_VERDICT.NO_GO
            ? "bg-red-500"
            : verdict === FEASIBILITY_VERDICT.MARGINAL
              ? "bg-amber-500"
              : "bg-[var(--color-accent)]";

    return (
        <div className="rounded-md border border-[var(--color-border-default)] bg-white overflow-hidden">
            <div className="px-3 py-2 bg-[var(--color-surface-panel)] border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-2">
                <span className="font-sans text-[11px] font-bold uppercase tracking-wider text-[var(--color-text-primary)]">
                    {t("title")}
                </span>
                <StatusBadge
                    status={verdict}
                    label={
                        verdict === FEASIBILITY_VERDICT.GO
                            ? t("feasible")
                            : verdict === FEASIBILITY_VERDICT.MARGINAL
                              ? t("marginal")
                              : t("noGo")
                    }
                />
            </div>

            <div className="grid grid-cols-3 divide-x divide-[var(--color-border-subtle)] border-b border-[var(--color-border-subtle)]">
                <div className="px-3 py-2.5">
                    <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                        {t("distance")}
                    </span>
                    <span className="font-mono text-[13px] font-bold text-[var(--color-text-primary)] tabular-nums mt-0.5 block">
                        {formatDistance(distanceM, 2)}
                    </span>
                </div>
                <div className="px-3 py-2.5">
                    <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                        {t("estTime")}
                    </span>
                    <span className="font-sans text-[13px] font-bold text-[var(--color-text-primary)] tabular-nums mt-0.5 block">
                        {t("minutesShort", { count: estimatedDurationMin })}
                    </span>
                </div>
                <div className="px-3 py-2.5">
                    <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                        {t("margin")}
                    </span>
                    <span
                        className={cn(
                            "font-mono text-[13px] font-bold tabular-nums mt-0.5 block",
                            verdict === FEASIBILITY_VERDICT.NO_GO
                                ? "text-red-600"
                                : verdict === FEASIBILITY_VERDICT.MARGINAL
                                  ? "text-amber-700"
                                  : "text-emerald-700"
                        )}
                    >
                        {marginPct >= 0 ? `+${marginPct.toFixed(1)}%` : `${marginPct.toFixed(1)}%`}
                    </span>
                </div>
            </div>

            <div className="px-3 py-2.5 space-y-1.5">
                <div className="flex items-center justify-between gap-2 text-[11px]">
                    <span className="font-sans text-[var(--color-text-secondary)]">
                        {t("energyLabel")}{" "}
                        <span
                            className={cn(
                                "font-mono font-semibold tabular-nums",
                                requiredWh > usableWh
                                    ? "text-red-600"
                                    : "text-[var(--color-text-primary)]"
                            )}
                        >
                            {Math.round(requiredWh)} / {Math.round(usableWh)} Wh
                        </span>
                    </span>
                    {windSpeedMs != null && (
                        <span className="font-sans text-[var(--color-text-muted)] tabular-nums shrink-0">
                            {t("wind", { speed: windSpeedMs.toFixed(1) })}
                        </span>
                    )}
                </div>
                <div className="w-full h-1 bg-slate-100 rounded-full overflow-hidden">
                    <div
                        className={`h-full transition-all duration-300 ${barColorClass}`}
                        style={{ width: `${Math.min(100, energyPct)}%` }}
                    />
                </div>
            </div>

            {trimmedOverride && (
                <div className="px-3 py-2.5 border-t border-[var(--color-border-subtle)] bg-[var(--color-surface-panel)]">
                    <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                        {t("overrideNote")}
                    </span>
                    <p className="text-xs font-sans text-[var(--color-text-primary)] mt-0.5 leading-relaxed">
                        {trimmedOverride}
                    </p>
                </div>
            )}
        </div>
    );
}

function rawLiveVerdictIsMarginalOrNoGo(
    v: string | undefined
): v is typeof FEASIBILITY_VERDICT.MARGINAL | typeof FEASIBILITY_VERDICT.NO_GO {
    return v === FEASIBILITY_VERDICT.MARGINAL || v === FEASIBILITY_VERDICT.NO_GO;
}
