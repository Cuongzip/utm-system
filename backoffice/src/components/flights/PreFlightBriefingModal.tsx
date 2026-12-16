import { useState } from "react";
import { useTranslations } from "next-intl";
import { useMutation } from "@tanstack/react-query";
import { ClipboardCheck, Loader2 } from "lucide-react";
import { Modal, ChamferButton, StatusBadge, Skeleton, ErrorState } from "@/components/ui";
import { useFlightBriefing } from "@/hooks";
import { assessFlight } from "@/generated/external-ais-ai/api/pre-flight-briefing/pre-flight-briefing";
import { translateStatusLabel, useAppLocale } from "@/i18n";
import type { Flight, FlightAssessment } from "@/types";
import { formatDateTime } from "@/utils";
import { BriefingSectionsGrid } from "./BriefingSectionsGrid";
import { BriefingAssessmentCallout } from "./BriefingAssessmentCallout";

interface PreFlightBriefingModalProps {
    isOpen: boolean;
    flightId?: string | null;
    flightNumber?: string | null;
    flight?: Flight | null;
    onClose: () => void;
}

export function PreFlightBriefingModal({
    isOpen,
    flightId,
    flightNumber,
    flight,
    onClose,
}: PreFlightBriefingModalProps) {
    const t = useTranslations("flights.briefing");
    const tCommon = useTranslations("common");
    const locale = useAppLocale();
    const {
        data: briefing,
        isLoading,
        isError,
        refetch,
    } = useFlightBriefing(flightId, isOpen && Boolean(flightId));
    const [assessment, setAssessment] = useState<FlightAssessment | null>(null);

    const assessMutation = useMutation({
        mutationFn: () => assessFlight(flightId!),
        meta: { defaultErrorMessage: t("assessFailed") },
        onSuccess: (res) => setAssessment(res),
    });

    const handleClose = () => {
        setAssessment(null);
        onClose();
    };

    const verdict = briefing?.verdict ?? "UNKNOWN";

    return (
        <Modal
            isOpen={isOpen}
            onClose={handleClose}
            title={flightNumber ? t("titleWithNumber", { flight: flightNumber }) : t("title")}
            maxWidth={680}
            footer={
                <div className="flex items-center justify-end w-full gap-2.5">
                    <ChamferButton variant="outline" size="sm" clip="xs" onClick={handleClose}>
                        {tCommon("close")}
                    </ChamferButton>
                    <ChamferButton
                        variant="dark"
                        size="sm"
                        clip="sm"
                        disabled={!flightId || assessMutation.isPending}
                        onClick={() => flightId && assessMutation.mutate()}
                    >
                        {assessMutation.isPending ? (
                            <Loader2 className="w-3.5 h-3.5 animate-spin" />
                        ) : (
                            <ClipboardCheck className="w-3.5 h-3.5" aria-hidden="true" />
                        )}
                        <span>
                            {assessMutation.isPending ? t("assessing") : t("runAssessment")}
                        </span>
                    </ChamferButton>
                </div>
            }
        >
            {isLoading ? (
                <div
                    role="status"
                    aria-busy="true"
                    aria-label={t("loading")}
                    className="flex flex-col gap-4"
                >
                    <div className="rounded border border-slate-200 bg-slate-50 p-3.5 flex items-center justify-between gap-3">
                        <div className="flex flex-col gap-1.5">
                            <Skeleton className="h-4 w-48" />
                            <Skeleton className="h-3 w-64" />
                        </div>
                        <Skeleton className="h-5 w-24" />
                    </div>
                    <div className="grid grid-cols-1 md:grid-cols-2 gap-px bg-slate-200 border border-slate-200 rounded-md overflow-hidden">
                        {Array.from({ length: 4 }).map((_, idx) => (
                            <div key={idx} className="bg-white p-3.5 flex flex-col gap-2">
                                <Skeleton className="h-3.5 w-28" />
                                <Skeleton className="h-4 w-40" />
                                <Skeleton className="h-3 w-32" />
                            </div>
                        ))}
                    </div>
                    <span className="sr-only">{t("loading")}</span>
                </div>
            ) : isError || !briefing ? (
                <ErrorState
                    title={t("loadErrorTitle")}
                    description={t("loadErrorDesc")}
                    onRetry={() => refetch()}
                />
            ) : (
                <div className="flex flex-col gap-4">
                    <div className="rounded-md border border-slate-200 bg-slate-50 px-3.5 py-3 flex flex-wrap items-center justify-between gap-3">
                        <div className="flex flex-col gap-0.5">
                            <span className="text-xs font-mono font-bold text-slate-900">
                                {briefing.route?.departureHub || t("origin")} →{" "}
                                {briefing.route?.arrivalHub || t("destination")}
                            </span>
                            <span className="text-[11px] font-sans text-slate-600 tabular-nums">
                                {t("cruiseSummary", {
                                    alt: briefing.route?.altitudeM ?? "--",
                                    count: briefing.route?.points?.length ?? 0,
                                })}
                                {briefing.generatedAt
                                    ? ` · ${formatDateTime(briefing.generatedAt)}`
                                    : ""}
                            </span>
                        </div>
                        <StatusBadge
                            status={verdict}
                            label={t("verdictBadge", {
                                verdict:
                                    translateStatusLabel(verdict, locale) ??
                                    verdict.replace(/_/g, " "),
                            })}
                        />
                    </div>

                    {flight &&
                        (flight.operationalIntentState ||
                            flight.authorizationUuid ||
                            flight.activationDeadline ||
                            flight.activationConfirmedAt) && (
                            <div className="rounded-md border border-slate-200 bg-white px-3.5 py-2.5 grid grid-cols-1 sm:grid-cols-2 gap-1.5 text-xs font-sans">
                                {flight.operationalIntentState && (
                                    <div className="flex items-center gap-2">
                                        <span className="text-[var(--color-text-muted)]">
                                            {t("intentState")}:
                                        </span>
                                        <StatusBadge
                                            status={flight.operationalIntentState}
                                            dotShape="circle"
                                        />
                                    </div>
                                )}
                                {flight.activationDeadline && (
                                    <div>
                                        <span className="text-[var(--color-text-muted)]">
                                            {t("activationDeadline")}:{" "}
                                        </span>
                                        <span className="font-mono text-slate-900 tabular-nums">
                                            {formatDateTime(flight.activationDeadline)}
                                        </span>
                                    </div>
                                )}
                                {flight.activationConfirmedAt && (
                                    <div>
                                        <span className="text-[var(--color-text-muted)]">
                                            {t("activationConfirmed")}:{" "}
                                        </span>
                                        <span className="font-mono text-slate-900 tabular-nums">
                                            {formatDateTime(flight.activationConfirmedAt)}
                                        </span>
                                    </div>
                                )}
                                {flight.authorizationUuid && (
                                    <div
                                        className="sm:col-span-2 truncate"
                                        title={flight.authorizationUuid}
                                    >
                                        <span className="text-[var(--color-text-muted)]">
                                            {t("authorizationUuid")}:{" "}
                                        </span>
                                        <span className="font-mono text-slate-900">
                                            {flight.authorizationUuid}
                                        </span>
                                    </div>
                                )}
                            </div>
                        )}

                    <BriefingSectionsGrid sections={briefing.sections} locale={locale} />

                    {assessment && (
                        <BriefingAssessmentCallout assessment={assessment} locale={locale} />
                    )}
                </div>
            )}
        </Modal>
    );
}
