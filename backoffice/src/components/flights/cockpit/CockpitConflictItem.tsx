"use client";

import { useLocale, useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { ShieldAlert } from "lucide-react";
import { toast } from "sonner";
import { StatusBadge } from "@/components/ui";
import { acknowledgeConflict, resolveConflict } from "@/generated/safety/api/conflicts/conflicts";
import { QUERY_KEYS, useConflictAdvice } from "@/hooks";
import type { AppLocale } from "@/i18n";
import { formatLocalizedMessage, localizeResponseAction, localizeServerText } from "@/utils";
import {
    RESOLUTION_STRATEGY,
    type Conflict,
    type Flight,
    type ResolutionAdviceOption,
} from "@/types";

interface CockpitConflictItemProps {
    conflict: Conflict;
    flight: Flight;
    entityMap: ReadonlyMap<string, string>;
}

export function CockpitConflictItem({ conflict, flight, entityMap }: CockpitConflictItemProps) {
    const t = useTranslations("flights.deck");
    const tConflicts = useTranslations("conflicts");
    const locale = useLocale() as AppLocale;
    const queryClient = useQueryClient();
    const { data: advice } = useConflictAdvice(conflict.id, Boolean(conflict.id));
    const topOption: ResolutionAdviceOption | undefined = advice?.options?.[0];

    const applyAdviceMutation = useMutation({
        mutationFn: async (opt: ResolutionAdviceOption) => {
            const strategy = opt.strategy?.toLowerCase() || RESOLUTION_STRATEGY.ALTITUDE_CHANGE;
            return resolveConflict(conflict.id, {
                strategy,
                actions: opt.recommendedActions ?? {
                    source: "cockpit",
                    rationale: opt.rationale || "Applied tactical resolution from Cockpit",
                },
            });
        },
        onSuccess: () => {
            toast.success(t("conflictResolvedToast"));
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.conflictsActive });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightCommands(flight.id) });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flightDetail(flight.id) });
        },
        meta: { defaultErrorMessage: t("conflictResolveFailed") },
    });

    const ackConflictMutation = useMutation({
        mutationFn: () => acknowledgeConflict(conflict.id),
        onSuccess: () => {
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.conflictsActive });
        },
        meta: { defaultErrorMessage: t("conflictResolveFailed") },
    });

    return (
        <div className="rounded border border-slate-700/85 bg-slate-800/75 p-2.5 space-y-2">
            <div className="flex items-center justify-between gap-2">
                <span className="font-sans text-xs font-bold uppercase text-white truncate min-w-0">
                    {conflict.conflictType && tConflicts.has(`types.${conflict.conflictType}`)
                        ? tConflicts(`types.${conflict.conflictType}`)
                        : (conflict.conflictType ?? "SEPARATION").replace(/_/g, " ")}
                </span>
                <span className="shrink-0">
                    <StatusBadge status={conflict.severity ?? "warning"} tone="dark" />
                </span>
            </div>

            {conflict.description && (
                <p className="text-xs font-sans text-slate-300 leading-relaxed">
                    {localizeServerText(
                        flight.flightNumber
                            ? conflict.description.replaceAll(flight.id, flight.flightNumber)
                            : conflict.description,
                        locale,
                        { entityMap, data: conflict.data }
                    )}
                </p>
            )}

            <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] font-mono tabular-nums text-slate-300">
                {conflict.separationDistance != null && (
                    <span>H-Sep: {Math.round(conflict.separationDistance)}m</span>
                )}
                {conflict.verticalSeparation != null && (
                    <span>V-Sep: {Math.round(conflict.verticalSeparation)}m</span>
                )}
                {conflict.timeToConflictSec != null && (
                    <span>TCPA: {Math.round(conflict.timeToConflictSec)}s</span>
                )}
            </div>

            {topOption && (
                <div className="rounded bg-slate-900/90 border border-slate-700 p-2 space-y-1.5">
                    <div className="flex items-center justify-between gap-2 text-[10px] font-sans font-bold uppercase text-amber-300">
                        <span className="inline-flex items-center gap-1 min-w-0 truncate">
                            <ShieldAlert className="w-3 h-3 shrink-0" aria-hidden="true" />
                            <span>{t("recommendedAction")}</span>
                        </span>
                        <span className="whitespace-nowrap shrink-0">
                            {topOption.commandType
                                ? localizeResponseAction(topOption.commandType, locale, true)
                                : topOption.strategy.toUpperCase()}
                        </span>
                    </div>
                    <p className="text-[11px] font-sans text-slate-300">
                        {formatLocalizedMessage(topOption.rationaleMessage, locale, {
                            entityMap,
                            fallbackText: topOption.rationale,
                        })}
                    </p>
                    <div className="flex items-center justify-end gap-1.5 pt-1">
                        <button
                            type="button"
                            disabled={ackConflictMutation.isPending}
                            onClick={() => ackConflictMutation.mutate()}
                            className="min-h-11 lg:min-h-0 lg:h-7 px-2.5 rounded border border-slate-600 bg-slate-800 hover:bg-slate-700 text-[11px] font-sans font-medium text-slate-200 whitespace-nowrap shrink-0 cursor-pointer disabled:opacity-45 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300"
                        >
                            {t("ackConflict")}
                        </button>
                        <button
                            type="button"
                            disabled={applyAdviceMutation.isPending}
                            onClick={() => applyAdviceMutation.mutate(topOption)}
                            className="min-h-11 lg:min-h-0 lg:h-7 px-2.5 rounded bg-white hover:bg-slate-200 text-[11px] font-sans font-semibold text-slate-950 whitespace-nowrap shrink-0 cursor-pointer disabled:opacity-45 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-slate-300"
                        >
                            {t("applyResolution")}
                        </button>
                    </div>
                </div>
            )}
        </div>
    );
}
