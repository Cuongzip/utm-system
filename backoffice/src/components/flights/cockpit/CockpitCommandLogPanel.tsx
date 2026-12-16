"use client";

import { useLocale, useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { StatusBadge } from "@/components/ui";
import { cancelCommand } from "@/generated/registry/api/drone-command-control/drone-command-control";
import { QUERY_KEYS } from "@/hooks";
import type { AppLocale } from "@/i18n";
import { formatTime, localizeResponseAction, localizeServerText } from "@/utils";
import { summarizeCommandParams } from "../routeProgressUtils";
import { COMMAND_STATUS, DEFAULT_COMMAND_STATUS, type DroneCommand, type Flight } from "@/types";

interface CockpitCommandLogPanelProps {
    flight: Flight;
    sortedCommands: DroneCommand[];
    hubCodeMap: Map<string, string>;
    entityMap: ReadonlyMap<string, string>;
}

export function CockpitCommandLogPanel({
    flight,
    sortedCommands,
    hubCodeMap,
    entityMap,
}: CockpitCommandLogPanelProps) {
    const t = useTranslations("flights.deck");
    const tCtrl = useTranslations("controlCenter");
    const tc = useTranslations("common");
    const locale = useLocale() as AppLocale;
    const queryClient = useQueryClient();

    const cancelCommandMutation = useMutation({
        mutationFn: async (cmd: DroneCommand) => {
            if (!flight.droneId) throw new Error(tCtrl("disabledReasons.selectAircraft"));
            return cancelCommand(flight.droneId, cmd.id);
        },
        onSuccess: () => {
            toast.success(t("commandCancelledToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightCommands(flight.id) });
            if (flight.droneId) {
                queryClient.invalidateQueries({
                    queryKey: QUERY_KEYS.droneCommands(flight.droneId),
                });
            }
        },
        meta: { defaultErrorMessage: t("commandCancelFailed") },
    });

    return (
        <div className="overflow-y-auto utm-scroll-dark divide-y divide-slate-800 max-h-80">
            {sortedCommands.length === 0 ? (
                <div className="px-3 py-8 text-center text-xs font-sans text-slate-300">
                    {tCtrl("noRecentCommands")}
                </div>
            ) : (
                sortedCommands.map((cmd) => {
                    const statusLower = (cmd.status ?? DEFAULT_COMMAND_STATUS).toLowerCase();
                    const canCancel =
                        statusLower === COMMAND_STATUS.PENDING ||
                        statusLower === COMMAND_STATUS.SENT;
                    const paramSummary = summarizeCommandParams(cmd.parameters, hubCodeMap);
                    const ackMs =
                        cmd.issuedAt && cmd.acknowledgedAt
                            ? Math.max(0, Date.parse(cmd.acknowledgedAt) - Date.parse(cmd.issuedAt))
                            : null;

                    return (
                        <div
                            key={cmd.id}
                            className="px-3 py-2 flex items-center justify-between gap-2 text-[11px]"
                        >
                            <div className="min-w-0 flex-1">
                                <div className="flex items-center gap-1.5 truncate">
                                    <span className="font-mono text-slate-300 tabular-nums shrink-0">
                                        {cmd.issuedAt || cmd.createdOn
                                            ? formatTime(cmd.issuedAt || cmd.createdOn)
                                            : "--:--:--"}
                                    </span>
                                    <span className="font-sans font-bold text-white uppercase">
                                        {localizeResponseAction(cmd.commandType, locale, true)}
                                    </span>
                                    {paramSummary && (
                                        <span className="font-mono text-slate-300 truncate">
                                            {paramSummary}
                                        </span>
                                    )}
                                </div>
                                {(ackMs != null || cmd.errorMessage) && (
                                    <div className="text-[10px] text-slate-300 truncate mt-0.5">
                                        {ackMs != null && (
                                            <span className="font-mono tabular-nums">
                                                ACK {ackMs}ms
                                            </span>
                                        )}
                                        {cmd.errorMessage && (
                                            <span className="font-sans text-red-400 ml-1">
                                                {localizeServerText(cmd.errorMessage, locale, {
                                                    entityMap,
                                                })}
                                            </span>
                                        )}
                                    </div>
                                )}
                            </div>
                            <div className="flex items-center gap-1.5 shrink-0">
                                {canCancel && (
                                    <button
                                        type="button"
                                        onClick={() => cancelCommandMutation.mutate(cmd)}
                                        disabled={cancelCommandMutation.isPending}
                                        className="px-2 py-0.5 rounded border border-slate-600 hover:bg-slate-800 text-[10px] font-sans font-medium text-slate-300 whitespace-nowrap shrink-0 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300"
                                    >
                                        {tc("cancel")}
                                    </button>
                                )}
                                <StatusBadge
                                    status={cmd.status ?? DEFAULT_COMMAND_STATUS}
                                    tone="dark"
                                />
                            </div>
                        </div>
                    );
                })
            )}
        </div>
    );
}
