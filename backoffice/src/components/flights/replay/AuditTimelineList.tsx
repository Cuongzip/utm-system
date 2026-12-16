import { useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { ShieldCheck } from "lucide-react";
import { EmptyState } from "@/components/ui";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import {
    formatDateTime,
    formatTime,
    localizeAlertTypeTitle,
    localizeResponseAction,
} from "@/utils";
import {
    EMERGENCY_TYPES,
    RESPONSE_ACTION,
    type Conflict,
    type EmergencyIncidentVm,
    type EmergencyType,
} from "@/types";
import type { ReplayEventWindowStatus } from "./useFlightReplayDossierData";

const INITIAL_CONFLICTS_VISIBLE = 3;

function getSeverityTone(severity: string): { dot: string; text: string } {
    const upper = severity.toUpperCase();
    if (upper === "CRITICAL" || upper === "HIGH" || upper === "EMERGENCY") {
        return {
            dot: "bg-[var(--color-status-alert-text)]",
            text: "text-[var(--color-status-alert-text)]",
        };
    }
    if (upper === "WARNING" || upper === "MEDIUM" || upper === "MODERATE") {
        return {
            dot: "bg-[var(--color-status-connecting-text)]",
            text: "text-[var(--color-status-connecting-text)]",
        };
    }
    return { dot: "bg-slate-400", text: "text-[var(--color-text-secondary)]" };
}

interface AuditTimelineRowProps {
    ts: string | null | undefined;
    title: string;
    severity: string;
    detailText: string;
    windowStatus: ReplayEventWindowStatus;
    totalFrames: number;
    locale: AppLocale;
    seekToTimestamp: (targetIsoOrMs?: string | number | null) => void;
}

function AuditTimelineRow({
    ts,
    title,
    severity,
    detailText,
    windowStatus,
    totalFrames,
    locale,
    seekToTimestamp,
}: AuditTimelineRowProps) {
    const td = useTranslations("flights.deck");
    const isOutOfWindow = windowStatus === "pre_flight" || windowStatus === "post_flight";
    const canSeek = totalFrames > 1 && windowStatus === "in_window";
    const sevTone = getSeverityTone(severity);
    const sevLabel = translateStatusLabel(severity, locale) ?? severity;

    return (
        <button
            type="button"
            disabled={!canSeek}
            aria-label={canSeek ? `${title} (${td("seekToEvent")})` : undefined}
            onClick={() => {
                if (canSeek) seekToTimestamp(ts);
            }}
            className={cn(
                "group w-full text-left px-3.5 py-2.5 transition-colors",
                canSeek
                    ? "hover:bg-slate-50/90 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                    : "cursor-default"
            )}
        >
            <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-2 min-w-0">
                    {ts && (
                        <span className="font-mono text-[11px] text-slate-500 tabular-nums shrink-0">
                            {isOutOfWindow ? formatDateTime(ts, "dd/MM HH:mm:ss") : formatTime(ts)}
                        </span>
                    )}
                    <span className="font-sans text-xs font-semibold text-slate-900 truncate">
                        {title}
                    </span>
                </div>
                <span
                    className={cn(
                        "inline-flex items-center gap-1.5 font-sans text-[11px] font-semibold shrink-0",
                        sevTone.text
                    )}
                >
                    <span
                        aria-hidden="true"
                        className={cn("w-1.5 h-1.5 rounded-full shrink-0", sevTone.dot)}
                    />
                    <span>{sevLabel}</span>
                </span>
            </div>
            {(detailText || canSeek || isOutOfWindow) && (
                <div className="flex items-center justify-between gap-2 mt-1">
                    <p
                        className="text-xs text-slate-600 line-clamp-1 flex-1 min-w-0"
                        title={detailText || undefined}
                    >
                        {detailText}
                    </p>
                    {canSeek ? (
                        <span
                            aria-hidden="true"
                            className="font-sans text-[11px] font-semibold text-[var(--color-accent)] opacity-0 group-hover:opacity-100 group-focus-visible:opacity-100 transition-opacity shrink-0"
                        >
                            {td("seekToEvent")}
                        </span>
                    ) : (
                        isOutOfWindow && (
                            <span className="font-sans text-[11px] text-[var(--color-text-muted)] shrink-0">
                                {td(
                                    windowStatus === "pre_flight"
                                        ? "preFlightEvent"
                                        : "postFlightEvent"
                                )}
                            </span>
                        )
                    )}
                </div>
            )}
        </button>
    );
}

interface AuditTimelineListProps {
    recordedIncidents: EmergencyIncidentVm[];
    recordedConflicts: Conflict[];
    totalFrames: number;
    seekToTimestamp: (targetIsoOrMs?: string | number | null) => void;
    getEventWindowStatus: (iso?: string | null) => ReplayEventWindowStatus;
    humanizeAuditText: (raw: string, data?: Record<string, unknown> | null) => string;
}

export function AuditTimelineList({
    recordedIncidents,
    recordedConflicts,
    totalFrames,
    seekToTimestamp,
    getEventWindowStatus,
    humanizeAuditText,
}: AuditTimelineListProps) {
    const td = useTranslations("flights.deck");
    const tEmergency = useTranslations("emergency");
    const tConflicts = useTranslations("conflicts");
    const locale = useLocale() as AppLocale;
    const [showAllConflicts, setShowAllConflicts] = useState(false);

    if (recordedIncidents.length === 0 && recordedConflicts.length === 0) {
        return (
            <div className="border-t border-slate-200/80 px-3.5">
                <EmptyState
                    compact
                    as="h2"
                    icon={ShieldCheck}
                    title={td("safetyNominalTitle")}
                    description={td("safetyNominalDesc")}
                    className="py-8"
                />
            </div>
        );
    }

    const visibleConflicts =
        showAllConflicts || recordedConflicts.length <= INITIAL_CONFLICTS_VISIBLE
            ? recordedConflicts
            : recordedConflicts.slice(0, INITIAL_CONFLICTS_VISIBLE);

    return (
        <>
            {recordedIncidents.length > 0 && (
                <section>
                    <div className="px-3.5 py-2 border-y border-slate-200/80 bg-slate-50/80 flex items-center justify-between gap-2">
                        <h2 className="font-sans text-[11px] font-semibold text-slate-600">
                            {td("recordedIncidentsLabel")}
                        </h2>
                        <span className="font-mono text-[11px] text-slate-500 tabular-nums">
                            {recordedIncidents.length}
                        </span>
                    </div>
                    <div className="divide-y divide-slate-200/80">
                        {recordedIncidents.map((inc) => {
                            const incTs = inc.detectedAt || inc.createdOn;
                            const incTitle =
                                inc.emergencyType &&
                                (EMERGENCY_TYPES as readonly string[]).includes(inc.emergencyType)
                                    ? tEmergency(`types.${inc.emergencyType as EmergencyType}`)
                                    : localizeAlertTypeTitle(
                                          inc.emergencyType || "INCIDENT",
                                          locale
                                      );
                            const actionTag =
                                inc.responseAction && inc.responseAction !== RESPONSE_ACTION.NONE
                                    ? localizeResponseAction(inc.responseAction, locale, true)
                                    : null;
                            const descText = inc.message
                                ? humanizeAuditText(inc.message, inc.detectionData)
                                : "";
                            return (
                                <AuditTimelineRow
                                    key={inc.id}
                                    ts={incTs}
                                    title={incTitle}
                                    severity={inc.severity}
                                    detailText={[actionTag, descText].filter(Boolean).join(" · ")}
                                    windowStatus={getEventWindowStatus(incTs)}
                                    totalFrames={totalFrames}
                                    locale={locale}
                                    seekToTimestamp={seekToTimestamp}
                                />
                            );
                        })}
                    </div>
                </section>
            )}

            {recordedConflicts.length > 0 && (
                <section>
                    <div className="px-3.5 py-2 border-y border-slate-200/80 bg-slate-50/80 flex items-center justify-between gap-2">
                        <h2 className="font-sans text-[11px] font-semibold text-slate-600">
                            {td("recordedConflictsLabel")}
                        </h2>
                        <span className="font-mono text-[11px] text-slate-500 tabular-nums">
                            {recordedConflicts.length}
                        </span>
                    </div>
                    <div className="divide-y divide-slate-200/80">
                        {visibleConflicts.map((c) => {
                            const cnfTs = c.detectedAt || c.createdOn;
                            const conflictTitle =
                                c.conflictType && tConflicts.has(`types.${c.conflictType}`)
                                    ? tConflicts(`types.${c.conflictType}`)
                                    : localizeAlertTypeTitle(
                                          c.conflictType ?? "SEPARATION",
                                          locale
                                      );
                            const descText = c.description
                                ? humanizeAuditText(c.description, c.data)
                                : "";
                            return (
                                <AuditTimelineRow
                                    key={c.id}
                                    ts={cnfTs}
                                    title={conflictTitle}
                                    severity={c.severity ?? "warning"}
                                    detailText={descText}
                                    windowStatus={getEventWindowStatus(cnfTs)}
                                    totalFrames={totalFrames}
                                    locale={locale}
                                    seekToTimestamp={seekToTimestamp}
                                />
                            );
                        })}
                    </div>
                    {recordedConflicts.length > INITIAL_CONFLICTS_VISIBLE && (
                        <button
                            type="button"
                            onClick={() => setShowAllConflicts((prev) => !prev)}
                            className="w-full px-3.5 py-2 border-t border-slate-200/80 text-xs font-sans font-semibold text-[var(--color-accent)] hover:bg-slate-50/90 transition-colors cursor-pointer text-center focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                        >
                            {showAllConflicts
                                ? td("showLessEvents")
                                : td("showAllEvents", { count: recordedConflicts.length })}
                        </button>
                    )}
                </section>
            )}
        </>
    );
}
