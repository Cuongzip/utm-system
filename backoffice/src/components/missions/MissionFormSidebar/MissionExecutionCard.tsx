import { useMemo, useState } from "react";
import { useRouter } from "next/navigation";
import { useTranslations } from "next-intl";
import { useMutation, useQueryClient } from "@tanstack/react-query";
import { toast } from "sonner";
import { ChevronRight, Pause, Play, Square } from "lucide-react";
import { ChamferButton, ConfirmDialog, StatusBadge } from "@/components/ui";
import { QUERY_KEYS, useFlightsAll } from "@/hooks";
import {
    abortExecution,
    pauseExecution,
    resumeExecution,
} from "@/generated/flight-ops/api/mission-executions/mission-executions";
import { MISSION_EXECUTION_STATUS, type Flight, type MissionExecution } from "@/types";

interface MissionExecutionCardProps {
    missionId?: string;
    latestExecution: MissionExecution | null;
}

export function MissionExecutionCard({ missionId, latestExecution }: MissionExecutionCardProps) {
    const router = useRouter();
    const t = useTranslations("missions");
    const queryClient = useQueryClient();
    const [confirmAbortOpen, setConfirmAbortOpen] = useState(false);
    const { data: allFlights = [] } = useFlightsAll();

    const flightMap = useMemo(() => {
        const map = new Map<string, Flight>();
        for (const f of allFlights) {
            if (f.id) map.set(f.id, f);
        }
        return map;
    }, [allFlights]);

    const invalidateExecutionQueries = () => {
        if (missionId) {
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.missionDetail(missionId) });
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.missionExecutions(missionId) });
        }
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.missions });
        queryClient.invalidateQueries({ queryKey: QUERY_KEYS.flights });
    };

    const pauseMutation = useMutation({
        mutationFn: (executionId: string) => pauseExecution(executionId),
        onSuccess: () => {
            toast.success(t("toasts.executionPaused"));
            invalidateExecutionQueries();
        },
        meta: { defaultErrorMessage: t("toasts.pauseFailed") },
    });

    const resumeMutation = useMutation({
        mutationFn: (executionId: string) => resumeExecution(executionId),
        onSuccess: () => {
            toast.success(t("toasts.executionResumed"));
            invalidateExecutionQueries();
        },
        meta: { defaultErrorMessage: t("toasts.resumeFailed") },
    });

    const abortMutation = useMutation({
        mutationFn: (executionId: string) => abortExecution(executionId, {}),
        onSuccess: () => {
            toast.success(t("toasts.executionAborted"));
            setConfirmAbortOpen(false);
            invalidateExecutionQueries();
        },
        meta: { defaultErrorMessage: t("toasts.abortFailed") },
    });

    if (!latestExecution) return null;

    const latestExecStatus = (latestExecution.status || "").toLowerCase();
    const canPauseExec = latestExecStatus === MISSION_EXECUTION_STATUS.IN_PROGRESS;
    const canResumeExec = latestExecStatus === MISSION_EXECUTION_STATUS.PAUSED;
    const canAbortExec = canPauseExec || canResumeExec;
    const isControlPending =
        pauseMutation.isPending || resumeMutation.isPending || abortMutation.isPending;

    return (
        <>
            <section className="-mx-5 px-5 pt-5 border-t border-[var(--color-border-subtle)] space-y-3.5">
                <div className="space-y-2.5">
                    <div className="flex items-center justify-between gap-2">
                        <h3 className="text-xs font-bold uppercase tracking-wider font-sans text-[var(--color-text-secondary)] tabular-nums">
                            {t("details.executionHeader", {
                                completed: latestExecution.completedLegs ?? 0,
                                total:
                                    latestExecution.totalLegs ?? latestExecution.legs?.length ?? 1,
                            })}
                        </h3>
                        <StatusBadge
                            status={latestExecution.status ?? MISSION_EXECUTION_STATUS.IN_PROGRESS}
                            dotShape="circle"
                        />
                    </div>

                    {(canPauseExec || canResumeExec || canAbortExec) && (
                        <div className="flex items-center gap-1.5">
                            {canPauseExec && (
                                <ChamferButton
                                    size="xs"
                                    variant="outline"
                                    disabled={isControlPending}
                                    onClick={() => pauseMutation.mutate(latestExecution.id!)}
                                >
                                    <Pause className="w-3 h-3" />
                                    <span>{t("details.pause")}</span>
                                </ChamferButton>
                            )}
                            {canResumeExec && (
                                <ChamferButton
                                    size="xs"
                                    variant="dark"
                                    disabled={isControlPending}
                                    onClick={() => resumeMutation.mutate(latestExecution.id!)}
                                >
                                    <Play className="w-3 h-3" />
                                    <span>{t("details.resume")}</span>
                                </ChamferButton>
                            )}
                            {canAbortExec && (
                                <ChamferButton
                                    size="xs"
                                    variant="outline"
                                    disabled={isControlPending}
                                    onClick={() => setConfirmAbortOpen(true)}
                                >
                                    <Square className="w-3 h-3 text-slate-600" />
                                    <span>{t("details.abort")}</span>
                                </ChamferButton>
                            )}
                        </div>
                    )}
                </div>

                {latestExecution.legs && latestExecution.legs.length > 0 && (
                    <div className="divide-y divide-[var(--color-border-subtle)] border-t border-[var(--color-border-subtle)]">
                        {latestExecution.legs.map((leg) => {
                            const matchedFlight = leg.flightId
                                ? flightMap.get(leg.flightId)
                                : undefined;
                            const flightLabel =
                                matchedFlight?.flightNumber ||
                                (leg.flightId
                                    ? t("details.assignedFlight")
                                    : t("details.pendingFlight"));

                            return (
                                <button
                                    key={leg.id}
                                    type="button"
                                    disabled={!leg.flightId}
                                    onClick={() =>
                                        leg.flightId &&
                                        router.push(`/dashboard/flights/${leg.flightId}`)
                                    }
                                    className="w-full py-2 px-1 rounded hover:bg-[var(--color-surface-subtle)] flex items-center justify-between gap-2 text-left transition-colors cursor-pointer disabled:cursor-default"
                                >
                                    <div className="font-mono text-xs flex items-center gap-2 min-w-0">
                                        <span className="text-[11px] text-[var(--color-text-muted)] font-semibold tabular-nums shrink-0">
                                            L{(leg.legIndex ?? 0) + 1}
                                        </span>
                                        <span className="text-slate-900 font-semibold truncate">
                                            {flightLabel}
                                        </span>
                                    </div>
                                    <div className="flex items-center gap-1.5 shrink-0">
                                        <StatusBadge
                                            status={
                                                matchedFlight?.status ??
                                                leg.status ??
                                                MISSION_EXECUTION_STATUS.PENDING
                                            }
                                        />
                                        {leg.flightId && (
                                            <ChevronRight className="w-3.5 h-3.5 text-[var(--color-text-muted)]" />
                                        )}
                                    </div>
                                </button>
                            );
                        })}
                    </div>
                )}
            </section>

            <ConfirmDialog
                isOpen={confirmAbortOpen}
                tone="danger"
                onClose={() => setConfirmAbortOpen(false)}
                onConfirm={() => {
                    if (latestExecution.id) abortMutation.mutate(latestExecution.id);
                }}
                title={t("details.abortDialogTitle")}
                description={t("details.abortDialogDesc")}
                confirmText={t("details.abortDialogConfirm")}
                loading={abortMutation.isPending}
            />
        </>
    );
}
