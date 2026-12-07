"use client";

import { useTranslations } from "next-intl";
import { AlertTriangle } from "lucide-react";
import { StatusBadge, TacticalCallout } from "@/components/ui";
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
    EMERGENCY_SEVERITY,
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

    const calloutTone = incident.severity === EMERGENCY_SEVERITY.WARNING ? "warning" : "critical";
    const typeLabel =
        incident.emergencyType &&
        (EMERGENCY_TYPES as readonly string[]).includes(incident.emergencyType)
            ? t(`types.${incident.emergencyType as EmergencyType}`)
            : incident.emergencyType
              ? formatStatusFallback(incident.emergencyType)
              : undefined;

    const detailRows: Array<{ label: string; value: string; mono?: boolean }> = [
        { label: t("modals.confirm.aircraft"), value: droneLabel, mono: true },
        { label: t("modals.confirm.flight"), value: flightLabel || "--", mono: true },
        {
            label: t("modals.details.severity"),
            value:
                translateStatusLabel(incident.severity ?? "critical", locale) ??
                formatStatusFallback("critical"),
        },
        {
            label: t("modals.details.actionRequired"),
            value: incident.responseAction
                ? localizeResponseAction(incident.responseAction, locale, true)
                : t("modals.details.operatorInspection"),
        },
        {
            label: t("modals.details.detectedAt"),
            value: formatDateTime(incident.detectedAt),
            mono: true,
        },
        {
            label: t("modals.details.currentStatus"),
            value:
                translateStatusLabel(incident.status ?? "active", locale) ??
                formatStatusFallback(incident.status ?? "active"),
        },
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

    return (
        <div className="flex flex-col gap-3.5">
            <TacticalCallout
                tone={calloutTone}
                icon={AlertTriangle}
                title={
                    incident.message
                        ? localizeServerText(incident.message, locale, {
                              entityMap,
                              data: incident.detectionData,
                          })
                        : typeLabel
                }
                description={
                    incident.resolutionNotes
                        ? localizeServerText(incident.resolutionNotes, locale, {
                              entityMap,
                          })
                        : undefined
                }
                rightSlot={
                    <StatusBadge
                        status={incident.status ?? DEFAULT_INCIDENT_STATUS}
                        dotShape="circle"
                    />
                }
            />

            <dl className="grid grid-cols-1 sm:grid-cols-2 gap-px bg-[var(--color-border-default)] border border-[var(--color-border-default)] rounded-md overflow-hidden">
                {detailRows.map((item) => (
                    <div
                        key={item.label}
                        className="bg-[var(--color-surface-panel)] px-3.5 py-2.5 flex flex-col gap-0.5 min-w-0"
                    >
                        <dt className="text-[10px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-muted)]">
                            {item.label}
                        </dt>
                        <dd
                            className={`text-xs font-semibold text-[var(--color-text-primary)] truncate ${
                                item.mono ? "font-mono tabular-nums" : "font-sans"
                            }`}
                        >
                            {item.value}
                        </dd>
                    </div>
                ))}
            </dl>

            {incident.timeline && incident.timeline.length > 0 && (
                <div className="flex flex-col gap-1.5">
                    <span className="text-[10px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-secondary)]">
                        {t("modals.details.incidentTimeline")}
                    </span>
                    <div className="border border-[var(--color-border-default)] rounded-md divide-y divide-[var(--color-border-default)] max-h-36 overflow-y-auto utm-scroll bg-[var(--color-surface-panel)]">
                        {incident.timeline.map((evt, idx) => {
                            const metaText = formatTimelineEntryData(evt.data, locale, {
                                entityMap,
                            });
                            return (
                                <div key={idx} className="px-3 py-2 flex flex-col gap-0.5 text-xs">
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
        </div>
    );
}
