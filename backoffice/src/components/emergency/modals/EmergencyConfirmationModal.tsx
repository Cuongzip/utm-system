"use client";

import { useEffect, useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { AlertTriangle, Check } from "lucide-react";
import { Modal, ChamferButton, StatusBadge, TacticalCallout } from "@/components/ui";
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
    onClose: () => void;
    onConfirmAction: (incidentId: string, approved: boolean) => void;
    submitting?: boolean;
}

export function EmergencyConfirmationModal({
    isOpen,
    pendingConfirmations,
    onClose,
    onConfirmAction,
    submitting = false,
}: EmergencyConfirmationModalProps) {
    const t = useTranslations("emergency");
    const locale = useAppLocale();
    const { data: drones = [] } = useDronesAll();
    const { data: flights = [] } = useFlightsAll();
    const entityMap = useEntityCodeMap();
    const [nowMs, setNowMs] = useState(() => Date.now());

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

    const footer = (
        <div className="flex items-center justify-between w-full gap-2">
            <div className="flex items-center gap-2">
                <ChamferButton
                    variant="outline"
                    size="sm"
                    clip="xs"
                    type="button"
                    onClick={onClose}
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
            <div className="flex items-center gap-2">
                <ChamferButton
                    variant="outline"
                    size="sm"
                    clip="xs"
                    type="button"
                    disabled={submitting}
                    onClick={() => onConfirmAction(current.incidentId, false)}
                >
                    <span>{t("activeList.reject")}</span>
                </ChamferButton>
                <ChamferButton
                    variant="dark"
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
            onClose={onClose}
            title={t("modals.confirm.title")}
            maxWidth="540px"
            footer={footer}
        >
            <div className="flex flex-col">
                <div className="pb-3.5 border-b border-[var(--color-border-subtle)] space-y-2">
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

                <dl className="grid grid-cols-2 gap-x-6 gap-y-3 py-3.5 border-b border-[var(--color-border-subtle)]">
                    <div>
                        <dt className="text-[11px] font-sans font-medium text-[var(--color-text-muted)]">
                            {t("modals.confirm.aircraft")}
                        </dt>
                        <dd className="text-xs font-mono font-semibold text-[var(--color-text-primary)] mt-0.5 truncate">
                            {droneLabel}
                        </dd>
                    </div>
                    <div>
                        <dt className="text-[11px] font-sans font-medium text-[var(--color-text-muted)]">
                            {t("modals.confirm.flight")}
                        </dt>
                        <dd className="text-xs font-mono font-semibold text-[var(--color-text-primary)] mt-0.5 truncate">
                            {flightLabel || "--"}
                        </dd>
                    </div>
                    <div>
                        <dt className="text-[11px] font-sans font-medium text-[var(--color-text-muted)]">
                            {t("detail.emergencyType")}
                        </dt>
                        <dd className="text-xs font-sans font-semibold text-[var(--color-text-primary)] mt-0.5 truncate">
                            {typeLabel}
                        </dd>
                    </div>
                    <div>
                        <dt className="text-[11px] font-sans font-medium text-[var(--color-text-muted)]">
                            {t("modals.confirm.protocol")}
                        </dt>
                        <dd className="text-xs font-sans font-medium text-[var(--color-text-secondary)] mt-0.5 break-words leading-snug">
                            {protocol?.name
                                ? localizeServerText(protocol.name, locale, { entityMap })
                                : t("modals.confirm.standardFailsafe")}
                        </dd>
                    </div>
                </dl>

                {(incident.operationalIntentState ||
                    incident.vnAuthorityTier ||
                    (incident.interdictionOrderLevel &&
                        incident.interdictionOrderLevel !== "none") ||
                    incident.groundRiskBufferM != null) && (
                    <dl className="mt-2.5 grid grid-cols-2 gap-px bg-[var(--color-border-default)] border border-[var(--color-border-default)] rounded-md overflow-hidden text-xs font-sans">
                        {incident.operationalIntentState && (
                            <div className="bg-[var(--color-surface-panel)] px-3 py-2">
                                <dt className="text-[10px] uppercase text-[var(--color-text-muted)]">
                                    {t("modals.confirm.oiState")}
                                </dt>
                                <dd className="font-semibold text-[var(--color-text-primary)] mt-0.5">
                                    {translateStatusLabel(
                                        incident.operationalIntentState,
                                        locale
                                    ) ?? formatStatusFallback(incident.operationalIntentState)}
                                </dd>
                            </div>
                        )}
                        {incident.groundRiskBufferM != null && (
                            <div className="bg-[var(--color-surface-panel)] px-3 py-2">
                                <dt className="text-[10px] uppercase text-[var(--color-text-muted)]">
                                    {t("detail.groundRiskBuffer")}
                                </dt>
                                <dd className="font-mono font-semibold text-[var(--color-text-primary)] mt-0.5 tabular-nums">
                                    {incident.groundRiskBufferM.toFixed(1)} m
                                </dd>
                            </div>
                        )}
                        {incident.vnAuthorityTier && (
                            <div className="bg-[var(--color-surface-panel)] px-3 py-2">
                                <dt className="text-[10px] uppercase text-[var(--color-text-muted)]">
                                    {t("modals.confirm.vnAuthorityTier")}
                                </dt>
                                <dd className="font-semibold text-[var(--color-text-primary)] mt-0.5">
                                    {translateStatusLabel(incident.vnAuthorityTier, locale) ??
                                        formatStatusFallback(incident.vnAuthorityTier)}
                                </dd>
                            </div>
                        )}
                        {incident.interdictionOrderLevel &&
                            incident.interdictionOrderLevel !== "none" && (
                                <div className="bg-[var(--color-surface-panel)] px-3 py-2">
                                    <dt className="text-[10px] uppercase text-[var(--color-text-muted)]">
                                        {t("modals.confirm.interdictionOrder")}
                                    </dt>
                                    <dd className="font-semibold text-[var(--color-text-primary)] mt-0.5">
                                        {translateStatusLabel(
                                            incident.interdictionOrderLevel,
                                            locale
                                        ) ?? formatStatusFallback(incident.interdictionOrderLevel)}
                                    </dd>
                                </div>
                            )}
                    </dl>
                )}

                {incident.estopSafetyGateTriggered && (
                    <TacticalCallout
                        tone="critical"
                        icon={AlertTriangle}
                        title={t("modals.confirm.estopGateWarning", {
                            grb: (incident.groundRiskBufferM ?? 0).toFixed(0),
                        })}
                        description={t("modals.confirm.estopTimeoutLandNotice")}
                        className="mt-2.5"
                    />
                )}

                <div className="mt-3.5 rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-panel)] overflow-hidden">
                    <div className="px-3.5 py-3 flex items-center justify-between gap-4">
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
                                    isUrgent ? "text-red-600" : "text-[var(--color-text-primary)]"
                                )}
                            >
                                {formatDuration(remainingSec)}
                            </span>
                        </div>
                    </div>
                    <div className="h-[3px] w-full bg-slate-200/80">
                        <div
                            className={cn(
                                "h-full transition-[width] duration-500",
                                isUrgent ? "bg-red-600" : "bg-amber-500"
                            )}
                            style={{ width: `${progressPct}%` }}
                        />
                    </div>
                </div>
            </div>
        </Modal>
    );
}
