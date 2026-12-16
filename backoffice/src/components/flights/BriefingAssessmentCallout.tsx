import { useTranslations } from "next-intl";
import { AlertTriangle, CheckCircle2, ClipboardCheck } from "lucide-react";
import { StatusBadge, TacticalCallout } from "@/components/ui";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import type { FlightAssessment } from "@/types";
import { formatLocalizedMessage } from "@/utils";

interface BriefingAssessmentCalloutProps {
    assessment: FlightAssessment;
    locale: AppLocale;
}

export function BriefingAssessmentCallout({ assessment, locale }: BriefingAssessmentCalloutProps) {
    const t = useTranslations("flights.briefing");
    const rawDecisionCode = assessment.ai?.decision ?? assessment.deterministicVerdict ?? "UNKNOWN";
    const decisionCodeNorm = rawDecisionCode.replace(/_/g, " ");
    const decisionLabel = translateStatusLabel(rawDecisionCode, locale);
    const assessmentTone =
        decisionCodeNorm.includes("NO GO") || decisionCodeNorm.includes("REJECT")
            ? "critical"
            : decisionCodeNorm.includes("CAUTION") || decisionCodeNorm.includes("MARGINAL")
              ? "warning"
              : "success";

    return (
        <TacticalCallout
            tone={assessmentTone}
            icon={ClipboardCheck}
            title={
                <span className="inline-flex items-center gap-2">
                    <span>{t("assessmentTitle")}</span>
                    {assessment.model && (
                        <span className="text-[10px] font-mono px-1.5 py-0.5 rounded bg-slate-200/80 text-slate-600">
                            {assessment.model}
                        </span>
                    )}
                </span>
            }
            description={
                assessment.ai?.humanSummaryMessage || assessment.ai?.humanSummary
                    ? formatLocalizedMessage(assessment.ai.humanSummaryMessage, locale, {
                          fallbackText: assessment.ai.humanSummary,
                      })
                    : undefined
            }
            rightSlot={<StatusBadge status={rawDecisionCode} label={decisionLabel} />}
        >
            {((assessment.ai?.blockingReasonMessages?.length ?? 0) > 0 ||
                (assessment.ai?.blockingReasons?.length ?? 0) > 0) && (
                <div className="flex flex-col gap-1 pt-1">
                    <span className="text-[10px] font-sans font-bold uppercase text-red-700 flex items-center gap-1">
                        <AlertTriangle className="w-3 h-3" />
                        {t("blockingReasons")}
                    </span>
                    <ul className="list-disc list-inside text-xs text-red-800 space-y-0.5">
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

            {((assessment.ai?.conditionMessages?.length ?? 0) > 0 ||
                (assessment.ai?.conditions?.length ?? 0) > 0) && (
                <div className="flex flex-col gap-1 pt-1">
                    <span className="text-[10px] font-sans font-bold uppercase text-amber-700 flex items-center gap-1">
                        <CheckCircle2 className="w-3 h-3" />
                        {t("operatingConditions")}
                    </span>
                    <ul className="list-disc list-inside text-xs text-slate-700 space-y-0.5">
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
        </TacticalCallout>
    );
}
