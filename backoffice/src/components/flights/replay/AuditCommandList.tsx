import { useState } from "react";
import { useLocale, useTranslations } from "next-intl";
import { summarizeCommandParams } from "../routeProgressUtils";
import { translateStatusLabel, type AppLocale } from "@/i18n";
import { cn } from "@/lib";
import { formatTime, localizeResponseAction } from "@/utils";
import { DEFAULT_COMMAND_STATUS, type DroneCommand } from "@/types";

const INITIAL_COMMANDS_VISIBLE = 5;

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

interface AuditCommandListProps {
    sortedCommands: DroneCommand[];
    hubCodeMap: Map<string, string>;
    totalFrames: number;
    seekToTimestamp: (targetIsoOrMs?: string | number | null) => void;
}

export function AuditCommandList({
    sortedCommands,
    hubCodeMap,
    totalFrames,
    seekToTimestamp,
}: AuditCommandListProps) {
    const td = useTranslations("flights.deck");
    const tCtrl = useTranslations("controlCenter");
    const locale = useLocale() as AppLocale;
    const [showAllCommands, setShowAllCommands] = useState(false);

    const visibleCommands =
        showAllCommands || sortedCommands.length <= INITIAL_COMMANDS_VISIBLE
            ? sortedCommands
            : sortedCommands.slice(0, INITIAL_COMMANDS_VISIBLE);

    return (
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
                            const paramSummary = summarizeCommandParams(cmd.parameters, hubCodeMap);
                            const cmdTs = cmd.issuedAt || cmd.createdOn;
                            const canSeek = totalFrames > 1 && Boolean(cmdTs);
                            const ackMs =
                                cmd.issuedAt && cmd.acknowledgedAt
                                    ? Math.max(
                                          0,
                                          Date.parse(cmd.acknowledgedAt) - Date.parse(cmd.issuedAt)
                                      )
                                    : null;
                            const rawStatus = cmd.status ?? DEFAULT_COMMAND_STATUS;
                            const statusLabel =
                                translateStatusLabel(rawStatus, locale) ?? rawStatus;
                            const cmdLabel = localizeResponseAction(cmd.commandType, locale, true);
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
    );
}
