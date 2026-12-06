"use client";

import { useTranslations } from "next-intl";
import { AlertTriangle, CheckCircle2 } from "lucide-react";
import { CustomSelect } from "@/components/ui";
import { useAppLocale } from "@/i18n";
import { formatDistance } from "@/utils";
import { STOPOVER_TYPE, type Drone, type PlannedLeg } from "@/types";
import { cleanAirspaceWarning, formatCandidateLabel } from "./executeMissionPlanUtils";

interface ExecutionLegsListProps {
    legs: PlannedLeg[];
    hubCodeMap: ReadonlyMap<string, string>;
    drones: Drone[];
    isRelayMode: boolean;
    autoAssign: boolean;
    legDroneIds: Record<number, string>;
    onSelectLegDrone: (legIndex: number, droneId: string) => void;
}

export function ExecutionLegsList({
    legs,
    hubCodeMap,
    drones,
    isRelayMode,
    autoAssign,
    legDroneIds,
    onSelectLegDrone,
}: ExecutionLegsListProps) {
    const t = useTranslations("missions");
    const locale = useAppLocale();

    return (
        <div className="form-group">
            <label className="form-label">
                {t("executeModal.flightLegs", { count: legs.length })}
            </label>
            <div className="rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] divide-y divide-[var(--color-border-subtle)] max-h-52 overflow-y-auto utm-scroll">
                {legs.map((leg) => {
                    const depCode = leg.departureHubId ? hubCodeMap.get(leg.departureHubId) : null;
                    const arrCode = leg.arrivalHubId ? hubCodeMap.get(leg.arrivalHubId) : null;
                    const originLabel = leg.departureHubName || depCode || t("executeModal.origin");
                    const destLabel =
                        leg.arrivalHubName || arrCode || t("executeModal.destination");
                    const fullRouteTitle = `${originLabel} → ${destLabel}`;
                    const stopoverSuffix =
                        leg.stopoverType &&
                        leg.stopoverType !== STOPOVER_TYPE.NONE &&
                        leg.groundTimeMinutes != null &&
                        leg.groundTimeMinutes > 0
                            ? ` · +${leg.groundTimeMinutes}m`
                            : "";
                    const legWarnings = Array.from(
                        new Set(
                            (leg.airspaceWarnings ?? []).map((w) =>
                                cleanAirspaceWarning(w, t, locale)
                            )
                        )
                    );

                    return (
                        <div key={leg.legIndex} className="px-3 py-2.5 flex flex-col gap-1.5">
                            <div className="flex items-center justify-between gap-2 text-xs font-mono">
                                <div
                                    className="flex items-center gap-2 min-w-0"
                                    title={fullRouteTitle}
                                >
                                    <span className="w-7 h-5 inline-flex items-center justify-center rounded bg-[var(--color-surface-card)] font-mono text-[10px] font-bold text-[var(--color-text-secondary)] shrink-0 tabular-nums">
                                        L{leg.legIndex + 1}
                                    </span>
                                    <span className="font-semibold text-[var(--color-text-primary)] truncate">
                                        {depCode || originLabel}
                                    </span>
                                    <span
                                        aria-hidden="true"
                                        className="text-[var(--color-text-muted)] shrink-0"
                                    >
                                        →
                                    </span>
                                    <span className="font-semibold text-[var(--color-text-primary)] truncate">
                                        {arrCode || destLabel}
                                    </span>
                                </div>
                                <div className="flex items-center gap-2 shrink-0">
                                    <span className="text-[11px] text-[var(--color-text-muted)] whitespace-nowrap tabular-nums">
                                        {formatDistance(leg.distanceMeters, 1)} ·{" "}
                                        {Math.round(leg.estimatedEnergyWh)} Wh
                                        {stopoverSuffix}
                                    </span>
                                    {!leg.airspaceSafe ? (
                                        <span title={t("executeModal.restrictedViolation")}>
                                            <AlertTriangle
                                                className="w-3.5 h-3.5 text-[var(--color-status-connecting-text)] shrink-0"
                                                aria-label={t("executeModal.restrictedViolation")}
                                            />
                                        </span>
                                    ) : (
                                        <span title={t("executeModal.feasible")}>
                                            <CheckCircle2
                                                className="w-3.5 h-3.5 text-[var(--color-status-online-text)] shrink-0"
                                                aria-label={t("executeModal.feasible")}
                                            />
                                        </span>
                                    )}
                                </div>
                            </div>

                            {!leg.airspaceSafe && (
                                <div className="pl-9 text-[11px] font-sans text-[var(--color-status-connecting-text)] space-y-0.5">
                                    {legWarnings.length > 0 ? (
                                        legWarnings.map((w, wIdx) => <p key={wIdx}>• {w}</p>)
                                    ) : (
                                        <p>• {t("executeModal.restrictedViolation")}</p>
                                    )}
                                </div>
                            )}

                            {isRelayMode && !autoAssign && (
                                <CustomSelect
                                    value={legDroneIds[leg.legIndex] || ""}
                                    onValueChange={(val) => onSelectLegDrone(leg.legIndex, val)}
                                    options={[
                                        {
                                            value: "",
                                            label: t("executeModal.autoSelectLeg"),
                                        },
                                        ...(leg.candidateDrones?.length
                                            ? leg.candidateDrones.map((c) => ({
                                                  value: c.droneId,
                                                  label: formatCandidateLabel(c, t, locale),
                                              }))
                                            : drones.map((d) => ({
                                                  value: d.id,
                                                  label: d.registrationNumber || d.model || d.id,
                                              }))),
                                    ]}
                                    placeholder={t("executeModal.selectLegDrone")}
                                />
                            )}
                        </div>
                    );
                })}
            </div>
        </div>
    );
}
