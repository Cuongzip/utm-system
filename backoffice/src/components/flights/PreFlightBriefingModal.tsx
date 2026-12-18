import { useState } from "react";
import { useTranslations } from "next-intl";
import { useMutation } from "@tanstack/react-query";
import { ClipboardCheck, Loader2 } from "lucide-react";
import {
    Modal,
    ChamferButton,
    CollapsibleFormSection,
    ReadoutGrid,
    StatusBadge,
    Skeleton,
    ErrorState,
    type ReadoutGridItem,
} from "@/components/ui";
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
    const [intentOpen, setIntentOpen] = useState(false);

    const assessMutation = useMutation({
        mutationFn: () => assessFlight(flightId!),
        meta: { defaultErrorMessage: t("assessFailed") },
        onSuccess: (res) => setAssessment(res),
    });

    const handleClose = () => {
        setAssessment(null);
        setIntentOpen(false);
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
                <div className="flex flex-wrap items-center justify-end w-full gap-2.5">
                    <ChamferButton variant="outline" size="sm" clip="sm" onClick={handleClose}>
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
                            <Loader2 className="w-3.5 h-3.5 animate-spin" aria-hidden="true" />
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
                    className="flex flex-col gap-5"
                >
                    <div className="pb-4 border-b border-[var(--color-border-subtle)] flex items-center justify-between gap-3">
                        <div className="flex flex-col gap-1.5">
                            <Skeleton className="h-4 w-48" />
                            <Skeleton className="h-3 w-64" />
                        </div>
                        <Skeleton className="h-5 w-24" />
                    </div>
                    <div className="grid grid-cols-1 md:grid-cols-2 gap-x-8 gap-y-5">
                        {Array.from({ length: 4 }).map((_, idx) => (
                            <div key={idx} className="flex flex-col gap-2">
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
                    wrapped={false}
                    title={t("loadErrorTitle")}
                    description={t("loadErrorDesc")}
                    onRetry={() => refetch()}
                />
            ) : (
                <div className="flex flex-col divide-y divide-[var(--color-border-subtle)]">
                    <div className="pb-4 flex flex-wrap items-center justify-between gap-3">
                        <div className="flex flex-col gap-1">
                            <span className="text-xs font-mono font-semibold text-[var(--color-text-primary)]">
                                {briefing.route?.departureHub || t("origin")} →{" "}
                                {briefing.route?.arrivalHub || t("destination")}
                            </span>
                            <span className="text-xs font-sans text-[var(--color-text-muted)] tabular-nums">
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

                    <div className="py-4">
                        <BriefingSectionsGrid sections={briefing.sections} locale={locale} />
                    </div>

                    {flight &&
                        (flight.operationalIntentState ||
                            flight.authorizationUuid ||
                            flight.activationDeadline ||
                            flight.activationConfirmedAt) && (
                            <CollapsibleFormSection
                                title={t("intentAndAuthSection")}
                                open={intentOpen}
                                onToggle={() => setIntentOpen((prev) => !prev)}
                                className="border-t-0 py-3"
                                contentClassName="mt-3"
                            >
                                <ReadoutGrid
                                    items={[
                                        ...(flight.operationalIntentState
                                            ? [
                                                  {
                                                      key: "intentState",
                                                      label: t("intentState"),
                                                      value: (
                                                          <StatusBadge
                                                              status={flight.operationalIntentState}
                                                              dotShape="circle"
                                                          />
                                                      ),
                                                  } satisfies ReadoutGridItem,
                                              ]
                                            : []),
                                        ...(flight.activationDeadline
                                            ? [
                                                  {
                                                      key: "activationDeadline",
                                                      label: t("activationDeadline"),
                                                      value: formatDateTime(
                                                          flight.activationDeadline
                                                      ),
                                                      mono: true,
                                                  } satisfies ReadoutGridItem,
                                              ]
                                            : []),
                                        ...(flight.activationConfirmedAt
                                            ? [
                                                  {
                                                      key: "activationConfirmed",
                                                      label: t("activationConfirmed"),
                                                      value: formatDateTime(
                                                          flight.activationConfirmedAt
                                                      ),
                                                      mono: true,
                                                  } satisfies ReadoutGridItem,
                                              ]
                                            : []),
                                        ...(flight.authorizationUuid
                                            ? [
                                                  {
                                                      key: "authorizationUuid",
                                                      label: t("authorizationUuid"),
                                                      value: (
                                                          <span
                                                              className="block truncate"
                                                              title={flight.authorizationUuid}
                                                          >
                                                              {flight.authorizationUuid}
                                                          </span>
                                                      ),
                                                      mono: true,
                                                  } satisfies ReadoutGridItem,
                                              ]
                                            : []),
                                    ]}
                                />
                            </CollapsibleFormSection>
                        )}

                    {assessment && (
                        <div className="pt-3.5">
                            <BriefingAssessmentCallout assessment={assessment} locale={locale} />
                        </div>
                    )}
                </div>
            )}
        </Modal>
    );
}
