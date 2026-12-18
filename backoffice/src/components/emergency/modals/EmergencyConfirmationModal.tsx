import { useEffect, useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { Check } from "lucide-react";
import {
    Modal,
    ChamferButton,
    CollapsibleFormSection,
    ReadoutGrid,
    StatusBadge,
    TacticalCallout,
    type ReadoutGridItem,
} from "@/components/ui";
import { formatStatusFallback, translateStatusLabel, useAppLocale } from "@/i18n";
import { cn } from "@/lib";
import { useDronesAll, useEntityCodeMap, useFlightsAll } from "@/hooks";
import { formatDuration, localizeServerText } from "@/utils";
import {
    EMERGENCY_SEVERITY,
    EMERGENCY_TYPES,
    RESPONSE_ACTION,
    RESPONSE_ACTIONS,
    type EmergencyType,
    type PendingConfirmationVm,
    type ResponseAction,
} from "@/types";

interface EmergencyConfirmationModalProps {
    isOpen: boolean;
    pendingConfirmations: PendingConfirmationVm[];
    onDismiss: (incidentId: string) => void;
    onConfirmAction: (incidentId: string, approved: boolean) => void;
    submitting?: boolean;
}

export function EmergencyConfirmationModal({
    isOpen,
    pendingConfirmations,
    onDismiss,
    onConfirmAction,
    submitting = false,
}: EmergencyConfirmationModalProps) {
    const t = useTranslations("emergency");
    const locale = useAppLocale();
    const { data: drones = [] } = useDronesAll();
    const { data: flights = [] } = useFlightsAll();
    const entityMap = useEntityCodeMap();
    const [nowMs, setNowMs] = useState(() => Date.now());
    const [openRegIncidentId, setOpenRegIncidentId] = useState<string | null>(null);

    const current = pendingConfirmations[0] ?? null;

    useEffect(() => {
        if (!isOpen || !current) return;
        const timer = setInterval(() => setNowMs(Date.now()), 1000);
        return () => clearInterval(timer);
    }, [isOpen, current]);

    const droneMap = useMemo(
        () =>
            new Map(
                drones
                    .filter((d) => d.id)
                    .map((d) => [d.id, d.registrationNumber || d.model || d.id])
            ),
        [drones]
    );

    const flightMap = useMemo(
        () => new Map(flights.filter((f) => f.id).map((f) => [f.id, f])),
        [flights]
    );

    if (!isOpen || !current) return null;

    const { incident, protocol, timeoutAt } = current;
    const totalTimeoutSec = Math.max(protocol?.confirmationTimeoutSeconds ?? 30, 1);
    const timeoutIso = timeoutAt || incident.confirmationTimeoutAt;
    const remainingSec = timeoutIso
        ? Math.max(0, Math.ceil((new Date(timeoutIso).getTime() - nowMs) / 1000))
        : totalTimeoutSec;
    const progressPct = Math.min(100, Math.max(0, (remainingSec / totalTimeoutSec) * 100));

    const severity = incident.severity ?? EMERGENCY_SEVERITY.WARNING;
    const isUrgent = remainingSec <= 10;

    const flight = incident.flightId ? flightMap.get(incident.flightId) : undefined;
    const flightLabel =
        flight?.flightNumber ||
        (incident.flightId && incident.flightId.length > 12
            ? `FLT-${incident.flightId.slice(0, 8).toUpperCase()}`
            : incident.flightId);
    const effectiveDroneId = incident.droneId || flight?.droneId;
    const droneLabel = effectiveDroneId
        ? droneMap.get(effectiveDroneId) ||
          (effectiveDroneId.length > 12
              ? `DRN-${effectiveDroneId.slice(0, 8).toUpperCase()}`
              : effectiveDroneId)
        : t("activeList.unknownDrone");

    const proposedAction =
        incident.responseAction ?? protocol?.responseAction ?? RESPONSE_ACTION.NONE;
    const actionDescription = (RESPONSE_ACTIONS as readonly string[]).includes(proposedAction)
        ? t(`actionDescriptions.${proposedAction as ResponseAction}`)
        : proposedAction;
    const remainingQueueCount = Math.max(0, pendingConfirmations.length - 1);
    const typeLabel =
        incident.emergencyType &&
        (EMERGENCY_TYPES as readonly string[]).includes(incident.emergencyType)
            ? t(`types.${incident.emergencyType as EmergencyType}`)
            : incident.emergencyType?.replace(/_/g, " ") || "--";
    const incidentMessage = (
        incident.message
            ? localizeServerText(incident.message, locale, {
                  entityMap,
                  data: incident.detectionData,
              })
            : typeLabel
    ).replace(/\b([A-Z]{2,}-[A-Z0-9-]+)\b/g, (m) => m.replaceAll("-", "\u2011"));

    const handleDismissCurrent = () => onDismiss(current.incidentId);

    const footer = (
        <div className="flex flex-wrap items-center justify-between w-full gap-2">
            <div className="flex items-center gap-2">
                <ChamferButton
                    variant="outline"
                    size="sm"
                    clip="sm"
                    type="button"
                    onClick={handleDismissCurrent}
                    disabled={submitting}
                >
                    {t("modals.confirm.dismiss")}
                </ChamferButton>
                {remainingQueueCount > 0 && (
                    <span className="text-[11px] font-sans text-[var(--color-text-muted)]">
                        {t("modals.confirm.morePending", { count: remainingQueueCount })}
                    </span>
                )}
            </div>
            <div className="flex flex-wrap items-center gap-2">
                <ChamferButton
                    variant="outline"
                    size="sm"
                    clip="sm"
                    type="button"
                    disabled={submitting}
                    onClick={() => onConfirmAction(current.incidentId, false)}
                >
                    <span>{t("activeList.reject")}</span>
                </ChamferButton>
                <ChamferButton
                    variant="danger"
                    size="sm"
                    clip="sm"
                    type="button"
                    disabled={submitting}
                    onClick={() => onConfirmAction(current.incidentId, true)}
                >
                    <Check className="w-3.5 h-3.5" aria-hidden="true" />
                    <span>{t("activeList.confirmAction")}</span>
                </ChamferButton>
            </div>
        </div>
    );

    return (
        <Modal
            isOpen={isOpen}
            onClose={handleDismissCurrent}
            title={t("modals.confirm.title")}
            maxWidth="540px"
            zIndexClass="z-[var(--z-emergency-modal)]"
            footer={footer}
        >
            <div className="flex flex-col gap-4">
                <div className="space-y-2">
                    <div className="flex items-center justify-between gap-2">
                        <StatusBadge status={severity} />
                        <span className="text-[11px] font-sans text-[var(--color-text-muted)] text-right">
                            {t("modals.confirm.supervisedDesc")}
                        </span>
                    </div>
                    <p className="text-[13px] font-sans font-normal text-[var(--color-text-primary)] leading-relaxed">
                        {incidentMessage}
                    </p>
                </div>

                <ReadoutGrid
                    items={[
                        {
                            key: "aircraft",
                            label: t("modals.confirm.aircraft"),
                            value: droneLabel,
                            mono: true,
                        },
                        {
                            key: "flight",
                            label: t("modals.confirm.flight"),
                            value: flightLabel || "--",
                            mono: true,
                        },
                        {
                            key: "emergencyType",
                            label: t("detail.emergencyType"),
                            value: typeLabel,
                        },
                        {
                            key: "protocol",
                            label: t("modals.confirm.protocol"),
                            value: protocol?.name
                                ? localizeServerText(protocol.name, locale, { entityMap })
                                : t("modals.confirm.standardFailsafe"),
                            valueClassName: "font-medium text-[var(--color-text-secondary)]",
                        },
                    ]}
                />

                {(incident.operationalIntentState ||
                    incident.vnAuthorityTier ||
                    (incident.interdictionOrderLevel &&
                        incident.interdictionOrderLevel !== "none") ||
                    incident.groundRiskBufferM != null) && (
                    <CollapsibleFormSection
                        title={t("modals.confirm.regulatorySection")}
                        open={openRegIncidentId === current.incidentId}
                        onToggle={() =>
                            setOpenRegIncidentId(
                                openRegIncidentId === current.incidentId ? null : current.incidentId
                            )
                        }
                        className="pt-3.5"
                        contentClassName="mt-3"
                    >
                        <ReadoutGrid
                            items={[
                                ...(incident.operationalIntentState
                                    ? [
                                          {
                                              key: "oiState",
                                              label: t("modals.confirm.oiState"),
                                              value:
                                                  translateStatusLabel(
                                                      incident.operationalIntentState,
                                                      locale
                                                  ) ??
                                                  formatStatusFallback(
                                                      incident.operationalIntentState
                                                  ),
                                          } satisfies ReadoutGridItem,
                                      ]
                                    : []),
                                ...(incident.groundRiskBufferM != null
                                    ? [
                                          {
                                              key: "grb",
                                              label: t("detail.groundRiskBuffer"),
                                              value: `${incident.groundRiskBufferM.toFixed(1)} m`,
                                              mono: true,
                                          } satisfies ReadoutGridItem,
                                      ]
                                    : []),
                                ...(incident.vnAuthorityTier
                                    ? [
                                          {
                                              key: "authority",
                                              label: t("modals.confirm.vnAuthorityTier"),
                                              value:
                                                  translateStatusLabel(
                                                      incident.vnAuthorityTier,
                                                      locale
                                                  ) ??
                                                  formatStatusFallback(incident.vnAuthorityTier),
                                          } satisfies ReadoutGridItem,
                                      ]
                                    : []),
                                ...(incident.interdictionOrderLevel &&
                                incident.interdictionOrderLevel !== "none"
                                    ? [
                                          {
                                              key: "interdiction",
                                              label: t("modals.confirm.interdictionOrder"),
                                              value:
                                                  translateStatusLabel(
                                                      incident.interdictionOrderLevel,
                                                      locale
                                                  ) ??
                                                  formatStatusFallback(
                                                      incident.interdictionOrderLevel
                                                  ),
                                          } satisfies ReadoutGridItem,
                                      ]
                                    : []),
                            ]}
                        />
                    </CollapsibleFormSection>
                )}

                {incident.estopSafetyGateTriggered && (
                    <div className="pt-3.5 border-t border-[var(--color-border-subtle)]">
                        <TacticalCallout
                            variant="inline"
                            tone="critical"
                            title={t("modals.confirm.estopGateWarning", {
                                grb: (incident.groundRiskBufferM ?? 0).toFixed(0),
                            })}
                            description={t("modals.confirm.estopTimeoutLandNotice")}
                        />
                    </div>
                )}

                <div className="-mx-4 sm:-mx-6 px-4 sm:px-6 pt-3.5 border-t border-[var(--color-border-subtle)] space-y-2.5">
                    <div className="flex items-center justify-between gap-4">
                        <div className="min-w-0">
                            <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                                {t("modals.confirm.proposedAction")}
                            </span>
                            <span className="text-[13px] font-sans font-semibold text-[var(--color-text-primary)] mt-0.5 block">
                                {actionDescription}
                            </span>
                        </div>
                        <div className="text-right shrink-0">
                            <span className="text-[11px] font-sans font-medium text-[var(--color-text-muted)] block">
                                {protocol?.autoExecuteOnTimeout === false
                                    ? t("modals.confirm.expiresIn")
                                    : t("modals.confirm.autoExecuteIn")}
                            </span>
                            <span
                                className={cn(
                                    "text-xs font-mono font-semibold tabular-nums mt-0.5 block",
                                    isUrgent
                                        ? "text-[var(--color-status-alert-text)]"
                                        : "text-[var(--color-text-primary)]"
                                )}
                            >
                                {formatDuration(remainingSec)}
                            </span>
                        </div>
                    </div>
                    <div className="h-[3px] w-full bg-slate-200/80 rounded-full overflow-hidden">
                        <div
                            className={cn(
                                "h-full transition-[width] duration-500",
                                isUrgent ? "bg-[var(--color-danger)]" : "bg-amber-500"
                            )}
                            style={{ width: `${progressPct}%` }}
                        />
                    </div>
                </div>
            </div>
        </Modal>
    );
}
