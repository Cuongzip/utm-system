import { useState } from "react";
import { useTranslations } from "next-intl";
import {
    CollapsibleFormSection,
    ReadoutGrid,
    StatusBadge,
    type ReadoutGridItem,
} from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, useAppLocale } from "@/i18n";
import {
    formatDateTime,
    formatTime,
    formatTimelineEntryData,
    localizeResponseAction,
    localizeServerText,
} from "@/utils";
import {
    DEFAULT_INCIDENT_STATUS,
    EMERGENCY_TYPES,
    type EmergencyIncidentVm,
    type EmergencyType,
} from "@/types";

interface IncidentOverviewTabProps {
    incident: EmergencyIncidentVm;
    droneLabel: string;
    flightLabel?: string;
    entityMap: ReadonlyMap<string, string>;
}

export function IncidentOverviewTab({
    incident,
    droneLabel,
    flightLabel,
    entityMap,
}: IncidentOverviewTabProps) {
    const t = useTranslations("emergency");
    const locale = useAppLocale();
    const [openIncidentId, setOpenIncidentId] = useState<string | null>(null);
    const secondaryOpen = openIncidentId === incident.id;

    const typeLabel =
        incident.emergencyType &&
        (EMERGENCY_TYPES as readonly string[]).includes(incident.emergencyType)
            ? t(`types.${incident.emergencyType as EmergencyType}`)
            : incident.emergencyType
              ? formatStatusFallback(incident.emergencyType)
              : undefined;

    const primaryRows: ReadoutGridItem[] = [
        { key: "aircraft", label: t("modals.confirm.aircraft"), value: droneLabel, mono: true },
        {
            key: "flight",
            label: t("modals.confirm.flight"),
            value: flightLabel || "--",
            mono: true,
        },
        {
            key: "severity",
            label: t("modals.details.severity"),
            value: <StatusBadge status={incident.severity ?? "critical"} />,
        },
        {
            key: "actionRequired",
            label: t("modals.details.actionRequired"),
            value: incident.responseAction
                ? localizeResponseAction(incident.responseAction, locale, true)
                : t("modals.details.operatorInspection"),
        },
        {
            key: "detectedAt",
            label: t("modals.details.detectedAt"),
            value: formatDateTime(incident.detectedAt),
            mono: true,
        },
        {
            key: "currentStatus",
            label: t("modals.details.currentStatus"),
            value: <StatusBadge status={incident.status ?? DEFAULT_INCIDENT_STATUS} />,
        },
    ];

    const secondaryRows: ReadoutGridItem[] = [
        ...(incident.operationalIntentState
            ? [
                  {
                      label: t("detail.oiState"),
                      value:
                          translateStatusLabel(incident.operationalIntentState, locale) ??
                          formatStatusFallback(incident.operationalIntentState),
                  },
              ]
            : []),
        ...(incident.diversionEnergyMarginPct != null || incident.diversionAirspaceVerified != null
            ? [
                  {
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
                  },
              ]
            : []),
        ...(incident.groundRiskBufferM != null
            ? [
                  {
                      label: t("detail.groundRiskBuffer"),
                      value: `${incident.groundRiskBufferM.toFixed(1)} m`,
                      mono: true,
                  },
              ]
            : []),
        ...(incident.vnAuthorityTier
            ? [
                  {
                      label: t("detail.vnAuthorityTier"),
                      value:
                          translateStatusLabel(incident.vnAuthorityTier, locale) ??
                          formatStatusFallback(incident.vnAuthorityTier),
                  },
              ]
            : []),
        ...(incident.interdictionOrderLevel && incident.interdictionOrderLevel !== "none"
            ? [
                  {
                      label: t("detail.interdictionOrder"),
                      value:
                          translateStatusLabel(incident.interdictionOrderLevel, locale) ??
                          formatStatusFallback(incident.interdictionOrderLevel),
                  },
              ]
            : []),
    ];

    const hasTimeline = Boolean(incident.timeline && incident.timeline.length > 0);
    const hasSecondaryContent = secondaryRows.length > 0 || hasTimeline;

    const headlineText = incident.message
        ? localizeServerText(incident.message, locale, {
              entityMap,
              data: incident.detectionData,
          })
        : typeLabel;
    const resolutionText = incident.resolutionNotes
        ? localizeServerText(incident.resolutionNotes, locale, {
              entityMap,
          })
        : undefined;

    return (
        <div className="space-y-4">
            <div className="space-y-1.5">
                <div className="flex items-start justify-between gap-3">
                    <p className="text-[13px] font-sans font-semibold text-[var(--color-text-primary)] leading-snug break-words min-w-0 flex-1">
                        {headlineText}
                    </p>
                    <StatusBadge
                        status={incident.status ?? DEFAULT_INCIDENT_STATUS}
                        className="shrink-0 mt-0.5"
                    />
                </div>
                {resolutionText && (
                    <p className="text-xs font-sans text-[var(--color-text-secondary)] leading-relaxed break-words">
                        {resolutionText}
                    </p>
                )}
            </div>

            <ReadoutGrid items={primaryRows} />

            {hasSecondaryContent && (
                <CollapsibleFormSection
                    title={t("modals.details.regulatoryAndTimelineSection")}
                    open={secondaryOpen}
                    onToggle={() => setOpenIncidentId(secondaryOpen ? null : incident.id)}
                    className="pt-3.5"
                    contentClassName="mt-3 space-y-3.5"
                >
                    {secondaryRows.length > 0 && <ReadoutGrid items={secondaryRows} />}

                    {hasTimeline && incident.timeline && (
                        <div
                            className={`flex flex-col gap-1.5 ${
                                secondaryRows.length > 0
                                    ? "pt-3.5 border-t border-[var(--color-border-subtle)]"
                                    : ""
                            }`}
                        >
                            <span className="text-[11px] font-sans font-semibold text-[var(--color-text-secondary)]">
                                {t("modals.details.incidentTimeline")}
                            </span>
                            <div className="divide-y divide-[var(--color-border-subtle)] max-h-36 overflow-y-auto utm-scroll">
                                {incident.timeline.map((evt, idx) => {
                                    const metaText = formatTimelineEntryData(evt.data, locale, {
                                        entityMap,
                                    });
                                    return (
                                        <div
                                            key={idx}
                                            className="py-2 flex flex-col gap-0.5 text-xs"
                                        >
                                            <div className="flex justify-between items-center gap-3">
                                                <span className="text-[var(--color-text-primary)] font-medium truncate">
                                                    {localizeServerText(evt.event, locale, {
                                                        entityMap,
                                                    })}
                                                </span>
                                                <span className="text-[var(--color-text-muted)] text-[11px] shrink-0 font-mono tabular-nums">
                                                    {formatTime(evt.timestamp)}
                                                </span>
                                            </div>
                                            {metaText && (
                                                <span className="text-[11px] font-sans text-[var(--color-text-muted)] truncate">
                                                    {metaText}
                                                </span>
                                            )}
                                        </div>
                                    );
                                })}
                            </div>
                        </div>
                    )}
                </CollapsibleFormSection>
            )}
        </div>
    );
}
