import { useTranslations } from "next-intl";
import { StatusBadge, getStatusDotClass } from "@/components/ui";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import type { FlightAssessment } from "@/types";
import { formatLocalizedMessage } from "@/utils";

interface BriefingAssessmentCalloutProps {
    assessment: FlightAssessment;
    locale: AppLocale;
}

export function BriefingAssessmentCallout({ assessment, locale }: BriefingAssessmentCalloutProps) {
    const t = useTranslations("flights.briefing");
    const rawDecisionCode = assessment.ai?.decision ?? assessment.deterministicVerdict ?? "UNKNOWN";
    const decisionLabel = translateStatusLabel(rawDecisionCode, locale);
    const summaryText =
        assessment.ai?.humanSummaryMessage || assessment.ai?.humanSummary
            ? formatLocalizedMessage(assessment.ai.humanSummaryMessage, locale, {
                  fallbackText: assessment.ai.humanSummary,
              })
            : undefined;

    const hasBlockingReasons =
        (assessment.ai?.blockingReasonMessages?.length ?? 0) > 0 ||
        (assessment.ai?.blockingReasons?.length ?? 0) > 0;
    const hasConditions =
        (assessment.ai?.conditionMessages?.length ?? 0) > 0 ||
        (assessment.ai?.conditions?.length ?? 0) > 0;

    return (
        <section className="space-y-3 font-sans">
            <div className="space-y-1.5">
                <div className="flex items-center justify-between gap-3">
                    <h3 className="text-[13px] font-semibold text-[var(--color-text-primary)]">
                        {t("assessmentTitle")}
                    </h3>
                    <StatusBadge status={rawDecisionCode} label={decisionLabel} />
                </div>
                {summaryText && (
                    <p className="text-xs text-[var(--color-text-secondary)] leading-relaxed">
                        {summaryText}
                    </p>
                )}
            </div>

            {hasBlockingReasons && (
                <div className="pt-2.5 border-t border-[var(--color-border-subtle)] space-y-1.5">
                    <span className="text-xs font-semibold text-[var(--color-text-primary)] inline-flex items-center gap-1.5">
                        <span
                            className={cn(
                                "w-1.5 h-1.5 rounded-full shrink-0",
                                getStatusDotClass("no_go")
                            )}
                            aria-hidden="true"
                        />
                        <span>{t("blockingReasons")}</span>
                    </span>
                    <ul className="list-disc list-inside text-xs text-[var(--color-text-secondary)] space-y-1 leading-relaxed">
                        {assessment.ai?.blockingReasonMessages &&
                        assessment.ai.blockingReasonMessages.length > 0
                            ? assessment.ai.blockingReasonMessages.map((m, i) => (
                                  <li key={i}>{formatLocalizedMessage(m, locale)}</li>
                              ))
                            : assessment.ai?.blockingReasons?.map((r, i) => (
                                  <li key={i}>
                                      {formatLocalizedMessage({ defaultMessage: r }, locale)}
                                  </li>
                              ))}
                    </ul>
                </div>
            )}

            {hasConditions && (
                <div className="pt-2.5 border-t border-[var(--color-border-subtle)] space-y-1.5">
                    <span className="text-xs font-semibold text-[var(--color-text-primary)] inline-flex items-center gap-1.5">
                        <span
                            className={cn(
                                "w-1.5 h-1.5 rounded-full shrink-0",
                                getStatusDotClass("caution")
                            )}
                            aria-hidden="true"
                        />
                        <span>{t("operatingConditions")}</span>
                    </span>
                    <ul className="list-disc list-inside text-xs text-[var(--color-text-secondary)] space-y-1 leading-relaxed">
                        {assessment.ai?.conditionMessages &&
                        assessment.ai.conditionMessages.length > 0
                            ? assessment.ai.conditionMessages.map((m, i) => (
                                  <li key={i}>{formatLocalizedMessage(m, locale)}</li>
                              ))
                            : assessment.ai?.conditions?.map((c, i) => (
                                  <li key={i}>
                                      {formatLocalizedMessage({ defaultMessage: c }, locale)}
                                  </li>
                              ))}
                    </ul>
                </div>
            )}
        </section>
    );
}
