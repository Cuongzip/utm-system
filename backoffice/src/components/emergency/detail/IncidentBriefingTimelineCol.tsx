import { useTranslations } from "next-intl";
import { ChamferCard, ReadoutGrid, type ReadoutGridItem } from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, useAppLocale } from "@/i18n";
import {
    localizeResponseAction,
    formatCoordinates,
    formatAltitude,
    formatDateTime,
    formatTime,
    formatTimelineEntryData,
    localizeServerText,
} from "@/utils";
import type { EmergencyIncidentVm } from "@/types";
import { RootCauseInvestigationCard } from "./RootCauseInvestigationCard";

interface IncidentBriefingTimelineColProps {
    incident: EmergencyIncidentVm;
    typeLabel: string;
    entityMap: ReadonlyMap<string, string>;
}

export function IncidentBriefingTimelineCol({
    incident,
    typeLabel,
    entityMap,
}: IncidentBriefingTimelineColProps) {
    const t = useTranslations("emergency");
    const locale = useAppLocale();

    const briefingItems: ReadoutGridItem[] = [
        {
            key: "coordinates",
            label: t("detail.coordinates"),
            value: formatCoordinates({
                latitude: incident.latitude,
                longitude: incident.longitude,
            }),
            mono: true,
        },
        {
            key: "altitudeMsl",
            label: t("detail.altitudeMsl"),
            value: formatAltitude(incident.altitude),
            mono: true,
        },
        {
            key: "emergencyType",
            label: t("detail.emergencyType"),
            value: typeLabel,
        },
        {
            key: "resolvedAt",
            label: t("detail.resolvedAt"),
            value: incident.resolvedAt ? formatDateTime(incident.resolvedAt) : "--",
            mono: true,
        },
        ...(incident.operationalIntentState
            ? [
                  {
                      key: "oiState",
                      label: t("detail.oiState"),
                      value:
                          translateStatusLabel(incident.operationalIntentState, locale) ??
                          formatStatusFallback(incident.operationalIntentState),
                  } satisfies ReadoutGridItem,
              ]
            : []),
        ...(incident.erpNotified != null || incident.contingentDeclaredAt
            ? [
                  {
                      key: "erpSla",
                      label: t("detail.erpSla"),
                      value: incident.erpNotified
                          ? incident.contingentDeclaredAt && incident.contingentNotifiedAt
                              ? t("detail.erpSentMs", {
                                    ms: Math.max(
                                        0,
                                        new Date(incident.contingentNotifiedAt).getTime() -
                                            new Date(incident.contingentDeclaredAt).getTime()
                                    ),
                                })
                              : t("detail.erpSent")
                          : t("detail.erpPending"),
                  } satisfies ReadoutGridItem,
              ]
            : []),
        ...(incident.lostC2ProcedureApplied
            ? [
                  {
                      key: "lostC2",
                      label: t("detail.lostC2Procedure"),
                      value: localizeResponseAction(incident.lostC2ProcedureApplied, locale, true),
                  } satisfies ReadoutGridItem,
              ]
            : []),
        ...(incident.diversionAirspaceVerified != null || incident.diversionEnergyMarginPct != null
            ? [
                  {
                      key: "diversionCheck",
                      label: t("detail.diversionCheck"),
                      value: [
                          incident.diversionAirspaceVerified != null
                              ? incident.diversionAirspaceVerified
                                  ? t("detail.airspaceVerified")
                                  : t("detail.airspaceUnverified")
                              : null,
                          incident.diversionEnergyMarginPct != null
                              ? t("detail.energyMarginValue", {
                                    pct: incident.diversionEnergyMarginPct.toFixed(1),
                                })
                              : null,
                      ]
                          .filter(Boolean)
                          .join(" / "),
                  } satisfies ReadoutGridItem,
              ]
            : []),
        ...(incident.groundRiskBufferM != null
            ? [
                  {
                      key: "groundRiskBuffer",
                      label: t("detail.groundRiskBuffer"),
                      value: `${incident.groundRiskBufferM.toFixed(1)} m`,
                      mono: true,
                  } satisfies ReadoutGridItem,
              ]
            : []),
        ...(incident.vnAuthorityTier
            ? [
                  {
                      key: "vnAuthorityTier",
                      label: t("detail.vnAuthorityTier"),
                      value:
                          translateStatusLabel(incident.vnAuthorityTier, locale) ??
                          formatStatusFallback(incident.vnAuthorityTier),
                  } satisfies ReadoutGridItem,
              ]
            : []),
        ...(incident.interdictionOrderLevel && incident.interdictionOrderLevel !== "none"
            ? [
                  {
                      key: "interdictionOrder",
                      label: t("detail.interdictionOrder"),
                      value:
                          translateStatusLabel(incident.interdictionOrderLevel, locale) ??
                          formatStatusFallback(incident.interdictionOrderLevel),
                  } satisfies ReadoutGridItem,
              ]
            : []),
    ];

    return (
        <div className="xl:col-span-5 flex flex-col gap-6">
            <ChamferCard size="lg" className="w-full">
                <div className="p-5 flex flex-col gap-3.5">
                    <div className="text-xs font-sans font-bold uppercase tracking-wider text-slate-900 border-b border-[var(--color-border-subtle)] pb-2.5">
                        {t("detail.briefingHeading")}
                    </div>

                    <p className="text-sm font-semibold text-slate-900 leading-snug">
                        {incident.message
                            ? localizeServerText(incident.message, locale, {
                                  entityMap,
                                  data: incident.detectionData,
                              })
                            : typeLabel}
                    </p>

                    <ReadoutGrid items={briefingItems} />

                    {incident.resolutionNotes && (
                        <div className="pt-3.5 border-t border-[var(--color-border-subtle)] space-y-1 font-sans">
                            <span className="text-xs font-semibold text-[var(--color-text-primary)] block">
                                {t("detail.resolutionNotes")}
                            </span>
                            <p className="text-xs text-[var(--color-text-secondary)] leading-relaxed break-words">
                                {localizeServerText(incident.resolutionNotes, locale, {
                                    entityMap,
                                })}
                            </p>
                        </div>
                    )}
                </div>
            </ChamferCard>

            <ChamferCard size="lg" className="w-full">
                <div className="p-5 flex flex-col gap-4">
                    <div className="text-xs font-sans font-bold uppercase tracking-wider text-slate-900 border-b border-slate-100 pb-2.5">
                        {t("detail.timelineHeading")}
                    </div>

                    {!incident.timeline || incident.timeline.length === 0 ? (
                        <p className="text-xs font-sans text-[var(--color-text-muted)] py-2">
                            {t("detail.noTimeline")}
                        </p>
                    ) : (
                        <div className="flex flex-col gap-3">
                            {incident.timeline.map((evt, idx) => {
                                const metaText = formatTimelineEntryData(evt.data, locale, {
                                    entityMap,
                                });
                                return (
                                    <div key={idx} className="flex gap-3">
                                        <div className="flex flex-col items-center pt-1">
                                            <div className="w-1.5 h-1.5 rounded-full bg-[var(--color-accent)] shrink-0" />
                                            {idx < (incident.timeline?.length ?? 0) - 1 && (
                                                <div className="w-px flex-1 bg-slate-200 mt-1" />
                                            )}
                                        </div>
                                        <div className="flex-1 pb-2 min-w-0">
                                            <div className="flex items-center justify-between gap-2">
                                                <span className="text-xs font-semibold text-slate-900">
                                                    {evt.event
                                                        ? localizeServerText(evt.event, locale, {
                                                              entityMap,
                                                          })
                                                        : t("detail.eventFallback")}
                                                </span>
                                                <span className="text-[11px] font-mono text-[var(--color-text-muted)] shrink-0 tabular-nums">
                                                    {formatTime(evt.timestamp)}
                                                </span>
                                            </div>
                                            {metaText && (
                                                <p className="text-[11px] font-sans text-[var(--color-text-muted)] mt-0.5 break-words">
                                                    {metaText}
                                                </p>
                                            )}
                                        </div>
                                    </div>
                                );
                            })}
                        </div>
                    )}
                </div>
            </ChamferCard>

            <RootCauseInvestigationCard
                key={`${incident.id}-${incident.lastModifiedOn ?? ""}`}
                incident={incident}
            />
        </div>
    );
}
