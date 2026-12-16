"use client";

import { useState } from "react";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { RefreshCw } from "lucide-react";
import { toast } from "sonner";
import { ChamferButton, StatusBadge } from "@/components/ui";
import { QUERY_KEYS } from "@/hooks";
import { assessFlightSora } from "@/generated/flight-ops/api/flights-flight-plans/flights-flight-plans";
import type { Flight, SoraAssessment } from "@/types";

interface FlightSoraCardProps {
    flightId?: string;
    flight?: Flight | null;
    isReadOnly?: boolean;
}

function formatSoraCode(
    value: string | null | undefined,
    labels: Record<string, string>
): string | null {
    const trimmed = value?.trim();
    if (!trimmed) return null;
    return labels[trimmed] ?? trimmed.replace(/_/g, " ");
}

export function FlightSoraCard({ flightId, flight, isReadOnly = false }: FlightSoraCardProps) {
    const t = useTranslations("flights.sora");
    const tToast = useTranslations("flights.toasts");
    const queryClient = useQueryClient();
    const [localAssessment, setLocalAssessment] = useState<SoraAssessment | null>(null);

    const assessMutation = useMutation({
        mutationFn: () => assessFlightSora(flightId!),
        meta: { defaultErrorMessage: tToast("soraFailed") },
        onSuccess: (res) => {
            setLocalAssessment(res);
            toast.success(tToast("soraAssessed"));
            if (flightId) {
                queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightDetail(flightId) });
            }
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
        },
    });

    const snapshot = localAssessment ?? flight?.soraAssessmentJson ?? null;
    const sailLevel = snapshot?.sailLevel ?? flight?.sailLevel;
    const initialGrc = snapshot?.initialGrc ?? flight?.initialGrc;
    const finalGrc = snapshot?.finalGrc ?? flight?.finalGrc;
    const initialArc = snapshot?.initialArc ?? flight?.initialArc;
    const residualArc = snapshot?.residualArc ?? flight?.residualArc;
    const groundRiskBufferM = snapshot?.groundRiskBufferM ?? flight?.groundRiskBufferM;
    const adjacentAreaRadiusKm = snapshot?.adjacentAreaRadiusKm ?? flight?.adjacentAreaRadiusKm;
    const tmprLevel = snapshot?.tmprLevel;
    const mtowClass = snapshot?.vietnamMtowClass;
    const pilotLicense = snapshot?.requiredPilotLicense;
    const permitAuthority = snapshot?.permitAuthority;
    const supervisionAuthority = snapshot?.supervisionAuthority;

    if (!flightId && !snapshot && !sailLevel) {
        return null;
    }

    const hasSoraData = Boolean(
        sailLevel ||
        initialGrc != null ||
        finalGrc != null ||
        initialArc ||
        residualArc ||
        groundRiskBufferM != null ||
        adjacentAreaRadiusKm != null
    );

    const tmprMap: Record<string, string> = {
        VLOS_DECONFLICTION: t("tmpr.VLOS_DECONFLICTION"),
        NONE: t("tmpr.NONE"),
        LOW: t("tmpr.LOW"),
        MEDIUM: t("tmpr.MEDIUM"),
        HIGH: t("tmpr.HIGH"),
    };

    const mtowMap: Record<string, string> = {
        LOAI_1: t("mtowClass.LOAI_1"),
        LOAI_2: t("mtowClass.LOAI_2"),
        LOAI_3: t("mtowClass.LOAI_3"),
        LOAI_4: t("mtowClass.LOAI_4"),
        LOAI_5: t("mtowClass.LOAI_5"),
    };

    const licenseMap: Record<string, string> = {
        EXEMPT: t("pilotLicense.EXEMPT"),
        CLASS_A: t("pilotLicense.CLASS_A"),
        CLASS_B: t("pilotLicense.CLASS_B"),
    };

    const authorityMap: Record<string, string> = {
        URGENT_RESCUE_NOTIFICATION: t("authority.URGENT_RESCUE_NOTIFICATION"),
        EXEMPT_UNDER_250G_VLOS: t("authority.EXEMPT_UNDER_250G_VLOS"),
        CUC_TAC_CHIEN: t("authority.CUC_TAC_CHIEN"),
        BO_TU_LENH_QUAN_KHU: t("authority.BO_TU_LENH_QUAN_KHU"),
        BO_CHQS_TINH: t("authority.BO_CHQS_TINH"),
        PK_KQ_REGIONAL_CENTER: t("authority.PK_KQ_REGIONAL_CENTER"),
    };

    const tmprDisplay = formatSoraCode(tmprLevel, tmprMap) ?? "--";
    const mtowLicenseParts = [
        formatSoraCode(mtowClass, mtowMap),
        formatSoraCode(pilotLicense, licenseMap),
    ].filter((part): part is string => Boolean(part));
    const mtowLicenseDisplay = mtowLicenseParts.length > 0 ? mtowLicenseParts.join(" · ") : "--";
    const permitDisplay = formatSoraCode(permitAuthority, authorityMap) ?? "--";
    const supervisionDisplay = formatSoraCode(supervisionAuthority, authorityMap) ?? "--";

    return (
        <div className="rounded-md border border-[var(--color-border-default)] bg-white overflow-hidden">
            <div className="px-3 py-2 bg-[var(--color-surface-panel)] border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-2">
                <span className="font-sans text-[11px] font-bold uppercase tracking-wider text-[var(--color-text-primary)]">
                    {t("title")}
                </span>
                <div className="flex items-center gap-2 shrink-0">
                    {sailLevel && <StatusBadge status={sailLevel} />}
                    {flightId && !isReadOnly && (
                        <ChamferButton
                            size="xs"
                            variant="outline"
                            disabled={assessMutation.isPending}
                            onClick={() => assessMutation.mutate()}
                        >
                            <RefreshCw
                                aria-hidden="true"
                                className={
                                    assessMutation.isPending ? "w-3 h-3 animate-spin" : "w-3 h-3"
                                }
                            />
                            <span>
                                {assessMutation.isPending ? t("recomputing") : t("recompute")}
                            </span>
                        </ChamferButton>
                    )}
                </div>
            </div>

            {assessMutation.isError && (
                <div
                    role="alert"
                    className="px-3 py-2 border-b border-[var(--color-border-subtle)] bg-[var(--color-status-alert-bg)] text-[11px] font-sans text-[var(--color-status-alert-text)]"
                >
                    {t("recomputeError")}
                </div>
            )}

            {!hasSoraData ? (
                <div className="px-3 py-3 text-xs font-sans text-[var(--color-text-muted)]">
                    {t("emptyState")}
                </div>
            ) : (
                <>
                    <div className="grid grid-cols-2 gap-px bg-[var(--color-border-subtle)] border-b border-[var(--color-border-subtle)]">
                        <div className="bg-white px-3 py-2.5">
                            <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                                {t("grcLabel")}
                            </span>
                            <span className="font-mono text-[13px] font-bold text-[var(--color-text-primary)] tabular-nums mt-0.5 block">
                                {initialGrc ?? "--"} → {finalGrc ?? "--"}
                            </span>
                        </div>

                        <div className="bg-white px-3 py-2.5">
                            <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                                {t("arcLabel")}
                            </span>
                            <span className="font-mono text-[13px] font-bold text-[var(--color-text-primary)] uppercase mt-0.5 block break-words">
                                {(initialArc ?? "--").replace(/_/g, "-")} →{" "}
                                {(residualArc ?? "--").replace(/_/g, "-")}
                            </span>
                        </div>

                        <div className="bg-white px-3 py-2.5">
                            <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                                {t("groundBufferLabel")}
                            </span>
                            <span className="font-mono text-[13px] font-bold text-[var(--color-text-primary)] tabular-nums mt-0.5 block">
                                {groundRiskBufferM != null ? `${groundRiskBufferM} m` : "--"}
                            </span>
                        </div>

                        <div className="bg-white px-3 py-2.5">
                            <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                                {t("adjacentAreaLabel")}
                            </span>
                            <span className="font-mono text-[13px] font-bold text-[var(--color-text-primary)] tabular-nums mt-0.5 block">
                                {adjacentAreaRadiusKm != null ? `${adjacentAreaRadiusKm} km` : "--"}
                            </span>
                        </div>
                    </div>

                    <dl className="px-3 py-2.5 space-y-1.5 text-xs font-sans bg-white">
                        <div className="flex items-baseline justify-between gap-2">
                            <dt className="text-[var(--color-text-muted)] shrink-0">
                                {t("tmprLabel")}
                            </dt>
                            <dd className="font-medium text-[var(--color-text-primary)] text-right break-words">
                                {tmprDisplay}
                            </dd>
                        </div>
                        <div className="flex items-baseline justify-between gap-2">
                            <dt className="text-[var(--color-text-muted)] shrink-0">
                                {t("mtowLicenseLabel")}
                            </dt>
                            <dd className="font-medium text-[var(--color-text-primary)] text-right break-words">
                                {mtowLicenseDisplay}
                            </dd>
                        </div>
                        <div className="flex items-baseline justify-between gap-2">
                            <dt className="text-[var(--color-text-muted)] shrink-0">
                                {t("permitLabel")}
                            </dt>
                            <dd className="font-medium text-[var(--color-text-primary)] text-right break-words">
                                {permitDisplay}
                            </dd>
                        </div>
                        <div className="flex items-baseline justify-between gap-2">
                            <dt className="text-[var(--color-text-muted)] shrink-0">
                                {t("supervisionLabel")}
                            </dt>
                            <dd className="font-medium text-[var(--color-text-primary)] text-right break-words">
                                {supervisionDisplay}
                            </dd>
                        </div>
                    </dl>
                </>
            )}
        </div>
    );
}
