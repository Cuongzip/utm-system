"use client";

import Link from "next/link";
import { useMemo } from "react";
import { useLocale, useTranslations } from "next-intl";
import { ArrowLeftRight, ShieldCheck } from "lucide-react";
import { ChamferButton, Modal, StatusBadge } from "@/components/ui";
import { useEntityCodeMap } from "@/hooks";
import { formatStatusFallback, type AppLocale } from "@/i18n";
import { isSeraRuleKey } from "@/types/conflict";
import {
    formatAltitude,
    formatCoordinates,
    formatDateTime,
    formatDistance,
    localizeServerText,
} from "@/utils";
import {
    CONFLICT_STATUS,
    DEFAULT_CONFLICT_SEVERITY,
    type AirspaceZone,
    type Conflict,
    type Flight,
} from "@/types";

interface ConflictDetailModalProps {
    isOpen: boolean;
    conflict: Conflict | null;
    flights: Flight[];
    airspaces?: AirspaceZone[];
    canResolve?: boolean;
    onClose: () => void;
    onResolve?: (conflict: Conflict) => void;
}

function readNum(rec: Record<string, unknown> | undefined, ...keys: string[]): number | null {
    if (!rec) return null;
    for (const key of keys) {
        const val = rec[key];
        if (typeof val === "number" && Number.isFinite(val)) return val;
    }
    return null;
}

function readStr(rec: Record<string, unknown> | undefined, ...keys: string[]): string | null {
    if (!rec) return null;
    for (const key of keys) {
        const val = rec[key];
        if (typeof val === "string" && val.trim()) return val.trim();
    }
    return null;
}

function formatFlightCode(
    flightId: string | undefined,
    flightMap: ReadonlyMap<string, string>,
    entityMap: ReadonlyMap<string, string>
): string | null {
    if (!flightId) return null;
    return (
        flightMap.get(flightId) ||
        entityMap.get(flightId) ||
        `FLT-${flightId.slice(0, 8).toUpperCase()}`
    );
}

export function ConflictDetailModal({
    isOpen,
    conflict,
    flights,
    airspaces = [],
    canResolve = true,
    onClose,
    onResolve,
}: ConflictDetailModalProps) {
    const locale = useLocale() as AppLocale;
    const t = useTranslations("conflicts");
    const tCommon = useTranslations("common");
    const entityMap = useEntityCodeMap();

    const flightMap = useMemo(
        () =>
            new Map(
                flights
                    .filter((f) => f.id)
                    .map((f) => [f.id, f.flightNumber || `FLT-${f.id.slice(0, 8).toUpperCase()}`])
            ),
        [flights]
    );

    const airspaceMap = useMemo(
        () =>
            new Map(
                airspaces
                    .filter((z) => z.id)
                    .map((z) => [z.id, z.code ? `${z.name} (${z.code})` : z.name || z.id])
            ),
        [airspaces]
    );

    if (!isOpen || !conflict) {
        return null;
    }

    const conflictCode = `CNF-${conflict.id.slice(0, 6).toUpperCase()}`;
    const formattedType =
        conflict.conflictType && t.has(`types.${conflict.conflictType}`)
            ? t(`types.${conflict.conflictType}`)
            : conflict.conflictType
              ? formatStatusFallback(conflict.conflictType)
              : t("fallbackType");

    const formattedStrategy = conflict.resolutionStrategy
        ? t.has(`strategies.${conflict.resolutionStrategy}`)
            ? t(`strategies.${conflict.resolutionStrategy}`)
            : formatStatusFallback(conflict.resolutionStrategy)
        : null;

    const localizedDesc = conflict.description
        ? localizeServerText(conflict.description, locale, {
              entityMap,
              data: conflict.data,
          })
        : "";

    const primaryLabel = formatFlightCode(conflict.primaryFlightId, flightMap, entityMap);
    const secondaryLabel = formatFlightCode(conflict.secondaryFlightId, flightMap, entityMap);
    const airspaceLabel = conflict.airspaceZoneId
        ? airspaceMap.get(conflict.airspaceZoneId) ||
          entityMap.get(conflict.airspaceZoneId) ||
          conflict.airspaceZoneId.slice(0, 8)
        : null;

    const coordsText =
        conflict.location?.latitude != null && conflict.location?.longitude != null
            ? formatCoordinates({
                  latitude: conflict.location.latitude,
                  longitude: conflict.location.longitude,
              })
            : null;

    const metrics: Array<{ label: string; value: string }> = [];
    if (conflict.separationDistance != null) {
        const minSep =
            conflict.minSeparationDistance != null
                ? ` / ${formatDistance(conflict.minSeparationDistance)}`
                : "";
        metrics.push({
            label: t("detail.cpaSeparation"),
            value: `${formatDistance(conflict.separationDistance)}${minSep}`,
        });
    }
    if (conflict.verticalSeparation != null) {
        metrics.push({
            label: t("detail.verticalSeparation"),
            value: formatAltitude(conflict.verticalSeparation),
        });
    }
    if (conflict.timeToConflictSec != null && conflict.timeToConflictSec > 0) {
        metrics.push({
            label: t("detail.timeToConflict"),
            value: `${conflict.timeToConflictSec}s`,
        });
    }
    if (conflict.sumHorizontalPaddingM != null || conflict.sumVerticalPaddingM != null) {
        metrics.push({
            label: t("detail.sumPadding"),
            value: `+${Math.round(conflict.sumHorizontalPaddingM ?? 0)}m / +${Math.round(conflict.sumVerticalPaddingM ?? 0)}m`,
        });
    }
    if (conflict.daaPersistenceCount != null && conflict.daaPersistenceCount > 0) {
        metrics.push({
            label: t("detail.daaPersistence"),
            value: String(conflict.daaPersistenceCount),
        });
    }
    if (conflict.altitude != null) {
        metrics.push({
            label: t("detail.conflictAltitude"),
            value: formatAltitude(conflict.altitude),
        });
    }
    if (coordsText) {
        metrics.push({
            label: t("detail.coordinates"),
            value: coordsText,
        });
    }

    const isTwoAircraftGeometry = Boolean(
        conflict.encounterGeometry &&
        conflict.encounterGeometry !== "unknown" &&
        conflict.encounterGeometry !== "airspace_or_single"
    );
    const hasSeraDetails = Boolean(
        isTwoAircraftGeometry || conflict.giveWayFlightId || conflict.rightOfWayRule
    );
    const giveWayLabel = formatFlightCode(conflict.giveWayFlightId, flightMap, entityMap);

    const actionsRec =
        conflict.resolutionActions && typeof conflict.resolutionActions === "object"
            ? (conflict.resolutionActions as Record<string, unknown>)
            : undefined;
    const actionTargetFlightId = readStr(actionsRec, "targetFlightId");
    const actionTargetFlightLabel = formatFlightCode(
        actionTargetFlightId ?? undefined,
        flightMap,
        entityMap
    );
    const actionTargetAlt = readNum(
        actionsRec,
        "targetAltitude",
        "targetAltitudeM",
        "altitudeM",
        "newAltitudeM"
    );
    const actionTargetSpeed = readNum(actionsRec, "targetSpeed", "targetSpeedMs", "speedMs");
    const rawActionSummary = readStr(actionsRec, "summary");
    const actionSummary = rawActionSummary
        ? localizeServerText(rawActionSummary, locale, { entityMap })
        : null;
    const rawActionNotes = readStr(actionsRec, "notes");
    const actionNotes = rawActionNotes
        ? localizeServerText(rawActionNotes, locale, { entityMap })
        : null;

    const isActionable =
        conflict.status !== CONFLICT_STATUS.RESOLVED &&
        conflict.status !== CONFLICT_STATUS.DISMISSED;

    return (
        <Modal
            isOpen={isOpen}
            onClose={onClose}
            title={t("detail.title")}
            maxWidth={640}
            footer={
                <div className="flex items-center justify-end gap-2.5 w-full">
                    <ChamferButton variant="outline" size="sm" clip="xs" onClick={onClose}>
                        {tCommon("close")}
                    </ChamferButton>
                    {isActionable && canResolve && onResolve && (
                        <ChamferButton
                            variant="dark"
                            size="sm"
                            clip="sm"
                            onClick={() => onResolve(conflict)}
                        >
                            <ShieldCheck className="w-3.5 h-3.5" aria-hidden="true" />
                            <span>{t("resolveBtn")}</span>
                        </ChamferButton>
                    )}
                </div>
            }
        >
            <div className="pb-3 border-b border-[var(--color-border-subtle)] space-y-2">
                <div className="flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-2 min-w-0">
                        <span className="font-mono text-xs font-semibold text-[var(--color-text-muted)]">
                            {conflictCode}
                        </span>
                        <span className="inline-block border border-[var(--color-border-default)] bg-[var(--color-surface-subtle)] text-[var(--color-text-primary)] font-sans text-[10px] font-bold px-2 py-0.5 rounded uppercase">
                            {formattedType}
                        </span>
                    </div>
                    <div className="flex items-center gap-3 shrink-0">
                        <StatusBadge status={conflict.severity ?? DEFAULT_CONFLICT_SEVERITY} />
                        <StatusBadge
                            status={conflict.status ?? CONFLICT_STATUS.DETECTED}
                            dotShape="circle"
                        />
                    </div>
                </div>
                <p className="text-[13px] font-sans text-[var(--color-text-primary)] leading-relaxed break-words">
                    {localizedDesc || t("detail.noDescription")}
                </p>
            </div>

            {(primaryLabel || secondaryLabel || airspaceLabel) && (
                <div className="rounded-md border border-[var(--color-border-default)] bg-[var(--color-surface-subtle)] px-3 py-2.5 flex flex-wrap items-center justify-between gap-3 text-xs font-sans">
                    {(primaryLabel || secondaryLabel) && (
                        <div className="flex flex-wrap items-center gap-2 min-w-0">
                            <span className="text-[11px] font-medium text-[var(--color-text-muted)]">
                                {t("detail.involvedFlights")}:
                            </span>
                            <div className="flex flex-wrap items-center gap-1.5 font-mono">
                                {conflict.primaryFlightId && primaryLabel && (
                                    <Link
                                        href={`/dashboard/flights/${conflict.primaryFlightId}`}
                                        className="min-h-11 lg:min-h-0 inline-flex items-center px-2 py-0.5 rounded bg-white text-[var(--color-text-primary)] font-bold border border-[var(--color-border-default)] hover:border-[var(--color-border-dark)] transition-colors no-underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                                    >
                                        {primaryLabel}
                                    </Link>
                                )}
                                {conflict.primaryFlightId && conflict.secondaryFlightId && (
                                    <ArrowLeftRight
                                        className="w-3.5 h-3.5 text-[var(--color-text-muted)] shrink-0"
                                        aria-label={t("inConflictWith")}
                                    />
                                )}
                                {conflict.secondaryFlightId && secondaryLabel && (
                                    <Link
                                        href={`/dashboard/flights/${conflict.secondaryFlightId}`}
                                        className="min-h-11 lg:min-h-0 inline-flex items-center px-2 py-0.5 rounded bg-white text-[var(--color-text-primary)] font-bold border border-[var(--color-border-default)] hover:border-[var(--color-border-dark)] transition-colors no-underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                                    >
                                        {secondaryLabel}
                                    </Link>
                                )}
                            </div>
                        </div>
                    )}

                    {airspaceLabel && (
                        <div className="flex items-center gap-1.5 min-w-0">
                            <span className="text-[11px] font-medium text-[var(--color-text-muted)] shrink-0">
                                {t("detail.airspaceZone")}:
                            </span>
                            <span className="font-semibold text-[var(--color-text-primary)] truncate">
                                {airspaceLabel}
                            </span>
                        </div>
                    )}
                </div>
            )}

            {(metrics.length > 0 ||
                (conflict.maxSeverity && conflict.maxSeverity !== conflict.severity)) && (
                <dl className="grid grid-cols-2 sm:grid-cols-3 gap-x-4 gap-y-2.5 rounded-md border border-[var(--color-border-default)] bg-white px-3.5 py-3">
                    {metrics.map((m) => (
                        <div key={m.label} className="min-w-0">
                            <dt className="text-[11px] font-sans font-medium text-[var(--color-text-muted)]">
                                {m.label}
                            </dt>
                            <dd className="font-mono text-xs font-semibold text-[var(--color-text-primary)] tabular-nums mt-0.5 break-words">
                                {m.value}
                            </dd>
                        </div>
                    ))}
                    {conflict.maxSeverity && conflict.maxSeverity !== conflict.severity && (
                        <div className="min-w-0">
                            <dt className="text-[11px] font-sans font-medium text-[var(--color-text-muted)]">
                                {t("detail.maxSeverity")}
                            </dt>
                            <dd className="mt-1">
                                <StatusBadge status={conflict.maxSeverity} />
                            </dd>
                        </div>
                    )}
                </dl>
            )}

            {hasSeraDetails && (
                <div className="rounded-md border border-[var(--color-border-default)] bg-white px-3.5 py-3 space-y-2">
                    <h4 className="font-sans text-[11px] font-bold uppercase tracking-wider text-[var(--color-text-primary)]">
                        {t("detail.seraHeading")}
                    </h4>
                    <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-4 gap-y-2 text-xs font-sans">
                        {isTwoAircraftGeometry && conflict.encounterGeometry && (
                            <div>
                                <dt className="text-[11px] text-[var(--color-text-muted)]">
                                    {t("detail.encounterGeometry")}
                                </dt>
                                <dd className="mt-0.5">
                                    <StatusBadge status={conflict.encounterGeometry} />
                                </dd>
                            </div>
                        )}
                        {conflict.giveWayFlightId && giveWayLabel && (
                            <div>
                                <dt className="text-[11px] text-[var(--color-text-muted)]">
                                    {t("detail.giveWayFlight")}
                                </dt>
                                <dd className="mt-0.5">
                                    <Link
                                        href={`/dashboard/flights/${conflict.giveWayFlightId}`}
                                        className="font-mono font-semibold text-[var(--color-text-primary)] hover:underline underline-offset-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                                    >
                                        {giveWayLabel}
                                    </Link>
                                </dd>
                            </div>
                        )}
                        {conflict.rightOfWayRule && (
                            <div className="sm:col-span-2">
                                <dt className="text-[11px] text-[var(--color-text-muted)]">
                                    {t("detail.rightOfWayRule")}
                                </dt>
                                <dd className="text-[var(--color-text-primary)] font-medium mt-0.5 break-words">
                                    {isSeraRuleKey(conflict.rightOfWayRule)
                                        ? t(`seraRules.${conflict.rightOfWayRule}`)
                                        : conflict.rightOfWayRule}
                                </dd>
                            </div>
                        )}
                    </dl>
                </div>
            )}

            <div className="rounded-md border border-[var(--color-border-default)] bg-white px-3.5 py-3 space-y-2">
                <h4 className="font-sans text-[11px] font-bold uppercase tracking-wider text-[var(--color-text-primary)]">
                    {t("detail.resolutionHeading")}
                </h4>
                <dl className="grid grid-cols-1 sm:grid-cols-2 gap-x-4 gap-y-2 text-xs font-sans">
                    {conflict.detectionMethod && (
                        <div>
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.detectionMethod")}
                            </dt>
                            <dd className="font-medium text-[var(--color-text-primary)] mt-0.5">
                                {formatStatusFallback(conflict.detectionMethod)}
                            </dd>
                        </div>
                    )}
                    {conflict.detectedAt && (
                        <div>
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.detectedAt")}
                            </dt>
                            <dd className="font-mono font-medium text-[var(--color-text-primary)] tabular-nums mt-0.5">
                                {formatDateTime(conflict.detectedAt)}
                            </dd>
                        </div>
                    )}
                    {formattedStrategy && (
                        <div>
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.resolutionStrategy")}
                            </dt>
                            <dd className="font-semibold text-[var(--color-text-primary)] mt-0.5">
                                {formattedStrategy}
                            </dd>
                        </div>
                    )}
                    {conflict.resolvedAt && (
                        <div>
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.resolvedAt")}
                            </dt>
                            <dd className="font-mono font-medium text-[var(--color-text-primary)] tabular-nums mt-0.5">
                                {formatDateTime(conflict.resolvedAt)}
                            </dd>
                        </div>
                    )}
                    {conflict.resolvedBy && (
                        <div>
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.resolvedBy")}
                            </dt>
                            <dd className="font-mono font-medium text-[var(--color-text-primary)] mt-0.5 break-all">
                                {conflict.resolvedBy}
                            </dd>
                        </div>
                    )}
                    {actionTargetFlightId && actionTargetFlightLabel && (
                        <div>
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.targetFlight")}
                            </dt>
                            <dd className="mt-0.5">
                                <Link
                                    href={`/dashboard/flights/${actionTargetFlightId}`}
                                    className="font-mono font-semibold text-[var(--color-text-primary)] hover:underline underline-offset-2 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)] rounded"
                                >
                                    {actionTargetFlightLabel}
                                </Link>
                            </dd>
                        </div>
                    )}
                    {actionTargetAlt != null && (
                        <div>
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.targetAltitude")}
                            </dt>
                            <dd className="font-mono font-semibold text-[var(--color-text-primary)] tabular-nums mt-0.5">
                                {formatAltitude(actionTargetAlt)}
                            </dd>
                        </div>
                    )}
                    {actionTargetSpeed != null && (
                        <div>
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.targetSpeed")}
                            </dt>
                            <dd className="font-mono font-semibold text-[var(--color-text-primary)] tabular-nums mt-0.5">
                                {actionTargetSpeed} m/s
                            </dd>
                        </div>
                    )}
                    {actionSummary && (
                        <div className="sm:col-span-2">
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.actionSummary")}
                            </dt>
                            <dd className="text-[var(--color-text-primary)] mt-0.5 break-words leading-relaxed">
                                {actionSummary}
                            </dd>
                        </div>
                    )}
                    {actionNotes && (
                        <div className="sm:col-span-2">
                            <dt className="text-[11px] text-[var(--color-text-muted)]">
                                {t("detail.operatorNotes")}
                            </dt>
                            <dd className="text-[var(--color-text-primary)] mt-0.5 break-words leading-relaxed">
                                {actionNotes}
                            </dd>
                        </div>
                    )}
                </dl>
            </div>
        </Modal>
    );
}
