import Link from "next/link";
import { useMemo, useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { ArrowLeftRight, ShieldCheck } from "lucide-react";
import { ChamferButton, Modal, StatusBadge } from "@/components/ui";
import { useEntityCodeMap } from "@/hooks";
import { formatStatusFallback, type AppLocale } from "@/i18n";
import { localizeServerText } from "@/utils";
import {
    CONFLICT_STATUS,
    DEFAULT_CONFLICT_SEVERITY,
    type AirspaceZone,
    type Conflict,
    type Flight,
} from "@/types";
import {
    ConflictPrimaryMetricsRow,
    ConflictTechnicalDetailsSection,
    formatConflictFlightCode,
} from "./ConflictMetricsPanel";
import { ResolutionActionPanel } from "./ResolutionActionPanel";

interface ConflictDetailModalProps {
    isOpen: boolean;
    conflict: Conflict | null;
    flights: Flight[];
    airspaces?: AirspaceZone[];
    canResolve?: boolean;
    onClose: () => void;
    onResolve?: (conflict: Conflict) => void;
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
    const [openTechnicalConflictId, setOpenTechnicalConflictId] = useState<string | null>(null);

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

    if (!isOpen || !conflict) return null;

    const technicalOpen = openTechnicalConflictId === conflict.id;
    const conflictCode = `CNF-${conflict.id.slice(0, 6).toUpperCase()}`;
    const formattedType =
        conflict.conflictType && t.has(`types.${conflict.conflictType}`)
            ? t(`types.${conflict.conflictType}`)
            : conflict.conflictType
              ? formatStatusFallback(conflict.conflictType)
              : t("fallbackType");

    const localizedDesc = conflict.description
        ? localizeServerText(conflict.description, locale, { entityMap, data: conflict.data })
        : "";

    const primaryLabel = formatConflictFlightCode(conflict.primaryFlightId, flightMap, entityMap);
    const secondaryLabel = formatConflictFlightCode(
        conflict.secondaryFlightId,
        flightMap,
        entityMap
    );
    const airspaceLabel = conflict.airspaceZoneId
        ? airspaceMap.get(conflict.airspaceZoneId) ||
          entityMap.get(conflict.airspaceZoneId) ||
          conflict.airspaceZoneId.slice(0, 8)
        : null;

    const isActionable =
        conflict.status !== CONFLICT_STATUS.RESOLVED &&
        conflict.status !== CONFLICT_STATUS.DISMISSED;

    return (
        <Modal
            isOpen={isOpen}
            onClose={onClose}
            title={t("detail.title")}
            maxWidth={620}
            footer={
                <div className="flex flex-wrap items-center justify-end gap-2.5 w-full">
                    <ChamferButton variant="outline" size="sm" clip="sm" onClick={onClose}>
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
            <div className="space-y-4">
                <div className="space-y-3">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex flex-wrap items-center gap-2 min-w-0">
                            <span className="font-mono text-xs font-semibold text-[var(--color-text-muted)] shrink-0">
                                {conflictCode}
                            </span>
                            <span
                                className="text-[var(--color-border-strong)] shrink-0"
                                aria-hidden="true"
                            >
                                ·
                            </span>
                            <span className="font-sans text-xs font-semibold text-[var(--color-text-primary)] truncate">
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

                    {(primaryLabel || secondaryLabel || airspaceLabel) && (
                        <div className="pt-1 flex flex-wrap items-center gap-x-6 gap-y-2 text-xs font-sans">
                            {(primaryLabel || secondaryLabel) && (
                                <div className="flex flex-wrap items-center gap-2 min-w-0">
                                    <span className="text-[var(--color-text-muted)]">
                                        {t("detail.involvedFlights")}:
                                    </span>
                                    <div className="flex flex-wrap items-center gap-1.5 font-mono">
                                        {conflict.primaryFlightId && primaryLabel && (
                                            <Link
                                                href={`/dashboard/flights/${conflict.primaryFlightId}`}
                                                className="min-h-11 lg:min-h-0 inline-flex items-center px-2 py-0.5 rounded-[4px] bg-[var(--color-surface-base)] text-[var(--color-text-primary)] font-bold border border-[var(--color-border-default)] hover:border-[var(--color-border-dark)] transition-colors no-underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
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
                                                className="min-h-11 lg:min-h-0 inline-flex items-center px-2 py-0.5 rounded-[4px] bg-[var(--color-surface-base)] text-[var(--color-text-primary)] font-bold border border-[var(--color-border-default)] hover:border-[var(--color-border-dark)] transition-colors no-underline focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--color-accent)]"
                                            >
                                                {secondaryLabel}
                                            </Link>
                                        )}
                                    </div>
                                </div>
                            )}

                            {airspaceLabel && (
                                <div className="flex items-center gap-1.5 min-w-0">
                                    <span className="text-[var(--color-text-muted)] shrink-0">
                                        {t("detail.airspaceZone")}:
                                    </span>
                                    <span className="font-semibold text-[var(--color-text-primary)] truncate">
                                        {airspaceLabel}
                                    </span>
                                </div>
                            )}
                        </div>
                    )}
                </div>

                <ConflictPrimaryMetricsRow conflict={conflict} />
                <ResolutionActionPanel
                    conflict={conflict}
                    flightMap={flightMap}
                    entityMap={entityMap}
                />
                <ConflictTechnicalDetailsSection
                    conflict={conflict}
                    flightMap={flightMap}
                    entityMap={entityMap}
                    open={technicalOpen}
                    onToggle={() => setOpenTechnicalConflictId(technicalOpen ? null : conflict.id)}
                />
            </div>
        </Modal>
    );
}
