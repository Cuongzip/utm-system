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

    const bufferAdjacentParts = [
        groundRiskBufferM != null ? `${groundRiskBufferM} m` : null,
        adjacentAreaRadiusKm != null ? `${adjacentAreaRadiusKm} km` : null,
    ].filter((part): part is string => Boolean(part));
    const bufferAdjacentDisplay =
        bufferAdjacentParts.length > 0 ? bufferAdjacentParts.join(" · ") : "--";

    return (
        <section className="space-y-3">
            <div className="flex items-center justify-between gap-2">
                <h3 className="font-sans text-xs font-bold uppercase tracking-wider text-[var(--color-text-secondary)]">
                    {t("title")}
                </h3>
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
                <p role="alert" className="text-xs font-sans text-[var(--color-status-alert-text)]">
                    {t("recomputeError")}
                </p>
            )}

            {!hasSoraData ? (
                <p className="text-xs font-sans text-[var(--color-text-muted)]">
                    {t("emptyState")}
                </p>
            ) : (
                <div className="space-y-3">
                    <div className="grid grid-cols-2 gap-x-4 py-2.5 border-y border-[var(--color-border-subtle)]">
                        <div className="pr-4 border-r border-[var(--color-border-subtle)]">
                            <span className="text-xs font-sans text-[var(--color-text-muted)] block">
                                {t("grcLabel")}
                            </span>
                            <span className="font-mono text-[13px] font-bold text-[var(--color-text-primary)] tabular-nums mt-1 block">
                                {initialGrc ?? "--"} → {finalGrc ?? "--"}
                            </span>
                        </div>

                        <div>
                            <span className="text-xs font-sans text-[var(--color-text-muted)] block">
                                {t("arcLabel")}
                            </span>
                            <span className="font-mono text-[13px] font-bold text-[var(--color-text-primary)] uppercase mt-1 block break-words">
                                {(initialArc ?? "--").replace(/_/g, "-")} →{" "}
                                {(residualArc ?? "--").replace(/_/g, "-")}
                            </span>
                        </div>
                    </div>

                    <dl className="space-y-2 text-xs font-sans">
                        <div className="flex items-baseline justify-between gap-4">
                            <dt className="text-[var(--color-text-muted)] shrink-0">
                                {t("groundBufferLabel")} / {t("adjacentAreaLabel")}
                            </dt>
                            <dd className="font-mono font-semibold text-[var(--color-text-primary)] tabular-nums text-right">
                                {bufferAdjacentDisplay}
                            </dd>
                        </div>

                        {tmprDisplay !== "--" && (
                            <div className="flex items-baseline justify-between gap-4">
                                <dt className="text-[var(--color-text-muted)] shrink-0">
                                    {t("tmprLabel")}
                                </dt>
                                <dd className="font-medium text-[var(--color-text-primary)] text-right break-words">
                                    {tmprDisplay}
                                </dd>
                            </div>
                        )}

                        <div className="flex items-baseline justify-between gap-4">
                            <dt className="text-[var(--color-text-muted)] shrink-0">
                                {t("mtowLicenseLabel")}
                            </dt>
                            <dd className="font-medium text-[var(--color-text-primary)] text-right break-words">
                                {mtowLicenseDisplay}
                            </dd>
                        </div>

                        <div className="flex items-baseline justify-between gap-4">
                            <dt className="text-[var(--color-text-muted)] shrink-0">
                                {t("permitLabel")}
                            </dt>
                            <dd className="font-medium text-[var(--color-text-primary)] text-right break-words">
                                {permitDisplay}
                            </dd>
                        </div>

                        {supervisionDisplay !== "--" && supervisionDisplay !== permitDisplay && (
                            <div className="flex items-baseline justify-between gap-4">
                                <dt className="text-[var(--color-text-muted)] shrink-0">
                                    {t("supervisionLabel")}
                                </dt>
                                <dd className="font-medium text-[var(--color-text-primary)] text-right break-words">
                                    {supervisionDisplay}
                                </dd>
                            </div>
                        )}
                    </dl>
                </div>
            )}
        </section>
    );
}
