"use client";

import { useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { ShieldCheck } from "lucide-react";
import { EmptyState } from "@/components/ui";
import { summarizeCommandParams } from "../routeProgressUtils";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import {
    formatDateTime,
    formatTime,
    localizeAlertTypeTitle,
    localizeResponseAction,
} from "@/utils";
import {
    DEFAULT_COMMAND_STATUS,
    EMERGENCY_TYPES,
    RESPONSE_ACTION,
    type Conflict,
    type DroneCommand,
    type EmergencyIncidentVm,
    type EmergencyType,
} from "@/types";
import type { ReplayEventWindowStatus } from "./useFlightReplayDossierData";

const INITIAL_COMMANDS_VISIBLE = 5;
const INITIAL_CONFLICTS_VISIBLE = 3;

function getCommandStatusTone(status: string): string {
    const upper = status.toUpperCase();
    if (upper === "COMPLETED" || upper === "ACKNOWLEDGED" || upper === "EXECUTED") {
        return "text-[var(--color-status-online-text)]";
    }
    if (
        upper === "CANCELLED" ||
        upper === "FAILED" ||
        upper === "REJECTED" ||
        upper === "EXPIRED"
    ) {
        return "text-[var(--color-status-alert-text)]";
    }
    if (upper === "PENDING" || upper === "IN_PROGRESS" || upper === "QUEUED") {
        return "text-[var(--color-status-connecting-text)]";
    }
    return "text-[var(--color-text-muted)]";
}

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
    return {
        dot: "bg-slate-400",
        text: "text-[var(--color-text-secondary)]",
    };
}

interface ReplayAuditTabProps {
    sortedCommands: DroneCommand[];
    recordedIncidents: EmergencyIncidentVm[];
    recordedConflicts: Conflict[];
    hubCodeMap: Map<string, string>;
    totalFrames: number;
    seekToTimestamp: (targetIsoOrMs?: string | number | null) => void;
    getEventWindowStatus: (iso?: string | null) => ReplayEventWindowStatus;
    humanizeAuditText: (raw: string, data?: Record<string, unknown> | null) => string;
}

export function ReplayAuditTab({
    sortedCommands,
    recordedIncidents,
    recordedConflicts,
    hubCodeMap,
    totalFrames,
    seekToTimestamp,
    getEventWindowStatus,
    humanizeAuditText,
}: ReplayAuditTabProps) {
    const td = useTranslations("flights.deck");
    const tCtrl = useTranslations("controlCenter");
    const tEmergency = useTranslations("emergency");
    const tConflicts = useTranslations("conflicts");
    const locale = useLocale() as AppLocale;
    const [showAllCommands, setShowAllCommands] = useState(false);
    const [showAllConflicts, setShowAllConflicts] = useState(false);

    const visibleCommands =
        showAllCommands || sortedCommands.length <= INITIAL_COMMANDS_VISIBLE
            ? sortedCommands
            : sortedCommands.slice(0, INITIAL_COMMANDS_VISIBLE);

    const visibleConflicts =
        showAllConflicts || recordedConflicts.length <= INITIAL_CONFLICTS_VISIBLE
            ? recordedConflicts
            : recordedConflicts.slice(0, INITIAL_CONFLICTS_VISIBLE);

    return (
        <div className="flex flex-col">
            <section>
                <div className="px-3.5 py-2 border-b border-slate-200/80 bg-slate-50/80 flex items-center justify-between gap-2">
                    <h2 className="font-sans text-[11px] font-semibold text-slate-600">
                        {td("flightCommandLog")}
                    </h2>
                    <span className="font-mono text-[11px] text-slate-500 tabular-nums">
                        {sortedCommands.length}
                    </span>
                </div>

                {sortedCommands.length === 0 ? (
                    <div className="px-3.5 py-5 text-center text-xs text-[var(--color-text-muted)] font-sans">
                        {tCtrl("noRecentCommands")}
                    </div>
                ) : (
                    <>
                        <div className="divide-y divide-slate-200/80">
                            {visibleCommands.map((cmd) => {
                                const paramSummary = summarizeCommandParams(
                                    cmd.parameters,
                                    hubCodeMap
                                );
                                const cmdTs = cmd.issuedAt || cmd.createdOn;
                                const canSeek = totalFrames > 1 && Boolean(cmdTs);
                                const ackMs =
                                    cmd.issuedAt && cmd.acknowledgedAt
                                        ? Math.max(
                                              0,
                                              Date.parse(cmd.acknowledgedAt) -
                                                  Date.parse(cmd.issuedAt)
                                          )
                                        : null;
                                const rawStatus = cmd.status ?? DEFAULT_COMMAND_STATUS;
                                const statusLabel =
                                    translateStatusLabel(rawStatus, locale) ?? rawStatus;
                                const cmdLabel = localizeResponseAction(
                                    cmd.commandType,
                                    locale,
                                    true
                                );
                                const secondaryMeta = [
                                    ackMs != null ? `ACK ${ackMs}ms` : null,
                                    paramSummary || null,
                                ]
                                    .filter(Boolean)
                                    .join(" · ");

                                return (
                                    <button
                                        key={cmd.id}
                                        type="button"
                                        disabled={!canSeek}
                                        aria-label={
                                            canSeek
                                                ? `${cmdLabel} ${cmdTs ? formatTime(cmdTs) : ""} (${td("seekToEvent")})`
                                                : undefined
                                        }
                                        onClick={() => seekToTimestamp(cmdTs)}
                                        className={cn(
                                            "group w-full text-left px-3.5 py-2 transition-colors",
                                            canSeek
                                                ? "hover:bg-slate-50/90 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                                                : "cursor-default"
                                        )}
                                    >
                                        <div className="flex items-center justify-between gap-2">
                                            <div className="flex items-center gap-2 min-w-0">
                                                <span className="font-mono text-[11px] text-slate-500 tabular-nums shrink-0">
                                                    {cmdTs ? formatTime(cmdTs) : "--:--:--"}
                                                </span>
                                                <span className="font-sans text-xs font-semibold text-slate-900 truncate">
                                                    {cmdLabel}
                                                </span>
                                            </div>
                                            <span
                                                className={cn(
                                                    "font-sans text-[11px] font-medium shrink-0",
                                                    getCommandStatusTone(rawStatus)
                                                )}
                                            >
                                                {statusLabel}
                                            </span>
                                        </div>
                                        {(secondaryMeta || canSeek) && (
                                            <div className="flex items-center justify-between gap-2 mt-0.5 min-h-[16px]">
                                                <span
                                                    className="font-mono text-[11px] text-[var(--color-text-muted)] truncate"
                                                    title={secondaryMeta || undefined}
                                                >
                                                    {secondaryMeta}
                                                </span>
                                                {canSeek && (
                                                    <span
                                                        aria-hidden="true"
                                                        className="font-sans text-[11px] font-semibold text-[var(--color-accent)] opacity-0 group-hover:opacity-100 group-focus-visible:opacity-100 transition-opacity shrink-0"
                                                    >
                                                        {td("seekToEvent")}
                                                    </span>
                                                )}
                                            </div>
                                        )}
                                    </button>
                                );
                            })}
                        </div>
                        {sortedCommands.length > INITIAL_COMMANDS_VISIBLE && (
                            <button
                                type="button"
                                onClick={() => setShowAllCommands((prev) => !prev)}
                                className="w-full px-3.5 py-2 border-t border-slate-200/80 text-xs font-sans font-semibold text-[var(--color-accent)] hover:bg-slate-50/90 transition-colors cursor-pointer text-center focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)]"
                            >
                                {showAllCommands
                                    ? td("showLessEvents")
                                    : td("showAllEvents", { count: sortedCommands.length })}
                            </button>
                        )}
                    </>
                )}
            </section>

            {recordedIncidents.length === 0 && recordedConflicts.length === 0 ? (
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
            ) : (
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
                                    const windowStatus = getEventWindowStatus(incTs);
                                    const isOutOfWindow =
                                        windowStatus === "pre_flight" ||
                                        windowStatus === "post_flight";
                                    const canSeek = totalFrames > 1 && windowStatus === "in_window";
                                    const incTitle =
                                        inc.emergencyType &&
                                        (EMERGENCY_TYPES as readonly string[]).includes(
                                            inc.emergencyType
                                        )
                                            ? tEmergency(
                                                  `types.${inc.emergencyType as EmergencyType}`
                                              )
                                            : localizeAlertTypeTitle(
                                                  inc.emergencyType || "INCIDENT",
                                                  locale
                                              );
                                    const sevTone = getSeverityTone(inc.severity);
                                    const sevLabel =
                                        translateStatusLabel(inc.severity, locale) ?? inc.severity;
                                    const actionTag =
                                        inc.responseAction &&
                                        inc.responseAction !== RESPONSE_ACTION.NONE
                                            ? localizeResponseAction(
                                                  inc.responseAction,
                                                  locale,
                                                  true
                                              )
                                            : null;
                                    const descText = inc.message
                                        ? humanizeAuditText(inc.message, inc.detectionData)
                                        : "";
                                    const line2Text = [actionTag, descText]
                                        .filter(Boolean)
                                        .join(" · ");

                                    return (
                                        <button
                                            key={inc.id}
                                            type="button"
                                            disabled={!canSeek}
                                            aria-label={
                                                canSeek
                                                    ? `${incTitle} (${td("seekToEvent")})`
                                                    : undefined
                                            }
                                            onClick={() => {
                                                if (canSeek) {
                                                    seekToTimestamp(incTs);
                                                }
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
                                                    {incTs && (
                                                        <span className="font-mono text-[11px] text-slate-500 tabular-nums shrink-0">
                                                            {isOutOfWindow
                                                                ? formatDateTime(
                                                                      incTs,
                                                                      "dd/MM HH:mm:ss"
                                                                  )
                                                                : formatTime(incTs)}
                                                        </span>
                                                    )}
                                                    <span className="font-sans text-xs font-semibold text-slate-900 truncate">
                                                        {incTitle}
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
                                                        className={cn(
                                                            "w-1.5 h-1.5 rounded-full shrink-0",
                                                            sevTone.dot
                                                        )}
                                                    />
                                                    <span>{sevLabel}</span>
                                                </span>
                                            </div>
                                            {(line2Text || canSeek || isOutOfWindow) && (
                                                <div className="flex items-center justify-between gap-2 mt-1">
                                                    <p
                                                        className="text-xs text-slate-600 line-clamp-1 flex-1 min-w-0"
                                                        title={line2Text || undefined}
                                                    >
                                                        {line2Text}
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
                                    const windowStatus = getEventWindowStatus(cnfTs);
                                    const isOutOfWindow =
                                        windowStatus === "pre_flight" ||
                                        windowStatus === "post_flight";
                                    const canSeek = totalFrames > 1 && windowStatus === "in_window";
                                    const conflictTitle =
                                        c.conflictType && tConflicts.has(`types.${c.conflictType}`)
                                            ? tConflicts(`types.${c.conflictType}`)
                                            : localizeAlertTypeTitle(
                                                  c.conflictType ?? "SEPARATION",
                                                  locale
                                              );
                                    const rawSev = c.severity ?? "warning";
                                    const sevTone = getSeverityTone(rawSev);
                                    const sevLabel = translateStatusLabel(rawSev, locale) ?? rawSev;
                                    const descText = c.description
                                        ? humanizeAuditText(c.description, c.data)
                                        : "";

                                    return (
                                        <button
                                            key={c.id}
                                            type="button"
                                            disabled={!canSeek}
                                            aria-label={
                                                canSeek
                                                    ? `${conflictTitle} (${td("seekToEvent")})`
                                                    : undefined
                                            }
                                            onClick={() => {
                                                if (canSeek) {
                                                    seekToTimestamp(cnfTs);
                                                }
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
                                                    {cnfTs && (
                                                        <span className="font-mono text-[11px] text-slate-500 tabular-nums shrink-0">
                                                            {isOutOfWindow
                                                                ? formatDateTime(
                                                                      cnfTs,
                                                                      "dd/MM HH:mm:ss"
                                                                  )
                                                                : formatTime(cnfTs)}
                                                        </span>
                                                    )}
                                                    <span className="font-sans text-xs font-semibold text-slate-900 truncate">
                                                        {conflictTitle}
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
                                                        className={cn(
                                                            "w-1.5 h-1.5 rounded-full shrink-0",
                                                            sevTone.dot
                                                        )}
                                                    />
                                                    <span>{sevLabel}</span>
                                                </span>
                                            </div>
                                            {(descText || canSeek || isOutOfWindow) && (
                                                <div className="flex items-center justify-between gap-2 mt-1">
                                                    <p
                                                        className="text-xs text-slate-600 line-clamp-1 flex-1 min-w-0"
                                                        title={descText || undefined}
                                                    >
                                                        {descText}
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
                                        : td("showAllEvents", {
                                              count: recordedConflicts.length,
                                          })}
                                </button>
                            )}
                        </section>
                    )}
                </>
            )}
        </div>
    );
}
