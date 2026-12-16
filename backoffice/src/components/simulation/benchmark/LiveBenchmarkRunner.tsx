import { useMemo, useState } from "react";
import { useTranslations } from "next-intl";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Activity, Download } from "lucide-react";
import { toast } from "sonner";
import {
    ChamferButton,
    ChamferCard,
    EmptyState,
    ErrorState,
    KpiStrip,
    Skeleton,
    StatusBadge,
} from "@/components/ui";
import { QUERY_KEYS, usePermissions } from "@/hooks";
import {
    cancelRun,
    getRun,
    listRuns,
    startRun,
} from "@/generated/safety/api/4d-foresight-benchmark/4d-foresight-benchmark";
import {
    BENCHMARK_JOB_STATUSES,
    type BenchmarkJob,
    type BenchmarkModeSummary,
    type BenchmarkRunPayload,
} from "@/types";
import { BenchmarkComparisonCharts } from "./BenchmarkComparisonCharts";
import { BenchmarkConfigCard } from "./BenchmarkConfigCard";
import { BenchmarkSummaryTable, buildBenchmarkKpiItems } from "./BenchmarkSummaryTable";
import { exportBenchmarkRunsCsv, sortBenchmarkSummaries } from "./benchmarkHelpers";

export function LiveBenchmarkRunner() {
    const t = useTranslations("simulation.benchmark");
    const queryClient = useQueryClient();
    const { canRunBenchmark } = usePermissions();

    const [selectedJobId, setSelectedJobId] = useState<string | null>(null);

    const runsQuery = useQuery({
        queryKey: QUERY_KEYS.foresightBenchmarkRuns,
        queryFn: () => listRuns(),
        retry: false,
        refetchInterval: (query) =>
            query.state.data?.some((r) => r.status === BENCHMARK_JOB_STATUSES.RUNNING)
                ? 2000
                : false,
    });

    const rawRecentRuns = useMemo(() => runsQuery.data ?? [], [runsQuery.data]);
    const resolvedJobId = selectedJobId ?? rawRecentRuns[0]?.jobId ?? null;

    const activeJobQuery = useQuery({
        queryKey: QUERY_KEYS.foresightBenchmarkRun(resolvedJobId ?? "none"),
        queryFn: () => getRun(resolvedJobId ?? ""),
        enabled: Boolean(resolvedJobId),
        refetchInterval: (query) =>
            query.state.data?.status === BENCHMARK_JOB_STATUSES.RUNNING ? 1500 : false,
    });

    const recentRuns = useMemo(() => {
        const freshActive = activeJobQuery.data;
        if (!freshActive?.jobId) return rawRecentRuns;
        return rawRecentRuns.map((job) => (job.jobId === freshActive.jobId ? freshActive : job));
    }, [activeJobQuery.data, rawRecentRuns]);

    const activeJob: BenchmarkJob | null = useMemo(() => {
        if (activeJobQuery.data) return activeJobQuery.data;
        if (!resolvedJobId) return null;
        return recentRuns.find((r) => r.jobId === resolvedJobId) ?? null;
    }, [activeJobQuery.data, recentRuns, resolvedJobId]);

    const anyJobRunning = useMemo(
        () =>
            activeJob?.status === BENCHMARK_JOB_STATUSES.RUNNING ||
            recentRuns.some((r) => r.status === BENCHMARK_JOB_STATUSES.RUNNING),
        [activeJob, recentRuns]
    );

    const startMutation = useMutation({
        mutationFn: (payload: BenchmarkRunPayload) => startRun(payload),
        onSuccess: (job) => {
            toast.success(t("startedToast"));
            if (job.jobId) {
                setSelectedJobId(job.jobId);
                queryClient.setQueryData(QUERY_KEYS.foresightBenchmarkRun(job.jobId), job);
            }
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.foresightBenchmarkRuns });
        },
        meta: { defaultErrorMessage: t("startError") },
    });

    const cancelMutation = useMutation({
        mutationFn: (jobId: string) => cancelRun(jobId),
        onSuccess: (job) => {
            toast.info(t("cancelledToast"));
            if (job.jobId) {
                queryClient.setQueryData(QUERY_KEYS.foresightBenchmarkRun(job.jobId), job);
            }
            queryClient.invalidateQueries({ queryKey: QUERY_KEYS.foresightBenchmarkRuns });
        },
        meta: { defaultErrorMessage: t("cancelError") },
    });

    const summaries = useMemo(() => activeJob?.summaries ?? [], [activeJob]);
    const sortedSummaries: BenchmarkModeSummary[] = useMemo(
        () => sortBenchmarkSummaries(summaries),
        [summaries]
    );
    const kpiItems = useMemo(() => buildBenchmarkKpiItems(summaries, t), [summaries, t]);

    const runningJobId =
        activeJob?.status === BENCHMARK_JOB_STATUSES.RUNNING ? (activeJob.jobId ?? null) : null;

    return (
        <div className="flex flex-col gap-5 w-full">
            <BenchmarkConfigCard
                canRunBenchmark={canRunBenchmark}
                anyJobRunning={anyJobRunning}
                isStarting={startMutation.isPending}
                isCancelling={cancelMutation.isPending}
                runningJobId={runningJobId}
                onStartRun={(payload) => startMutation.mutate(payload)}
                onCancelRun={(jobId) => cancelMutation.mutate(jobId)}
            />

            {recentRuns.length > 0 && (
                <div className="flex flex-wrap items-center justify-between gap-3">
                    <div className="flex flex-wrap items-center gap-2">
                        <span className="text-[11px] font-sans font-bold uppercase tracking-wider text-[var(--color-text-muted)]">
                            {t("recentRunsLabel")}:
                        </span>
                        {recentRuns.slice(0, 5).map((job) => {
                            const selected = job.jobId === activeJob?.jobId;
                            return (
                                <button
                                    key={job.jobId}
                                    type="button"
                                    aria-pressed={selected}
                                    onClick={() => job.jobId && setSelectedJobId(job.jobId)}
                                    className={`inline-flex items-center gap-2 px-2.5 py-1 text-xs font-mono cursor-pointer transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-[var(--color-accent)] ${
                                        selected
                                            ? "chamfer-xs bg-[var(--color-accent)] text-white"
                                            : "chamfer-border-xs [--chamfer-border:#cbd5e1] hover:[--chamfer-border:#64748b] [--chamfer-bg:#ffffff] text-slate-700"
                                    }`}
                                >
                                    <span>
                                        {t("runPillLabel", {
                                            uav: job.config?.uavCount ?? "--",
                                            seeds: job.config?.seeds ?? "--",
                                        })}
                                    </span>
                                    <StatusBadge
                                        status={job.status ?? BENCHMARK_JOB_STATUSES.RUNNING}
                                        tone={selected ? "dark" : "light"}
                                    />
                                </button>
                            );
                        })}
                    </div>

                    {(activeJob?.runs?.length ?? 0) > 0 && (
                        <ChamferButton
                            variant="outline"
                            size="xs"
                            clip="xs"
                            onClick={() =>
                                exportBenchmarkRunsCsv(
                                    activeJob?.runs ?? [],
                                    activeJob?.config?.uavCount ?? 25
                                )
                            }
                        >
                            <Download className="w-3.5 h-3.5" />
                            <span>{t("downloadCsv")}</span>
                        </ChamferButton>
                    )}
                </div>
            )}

            {activeJob && (
                <ChamferCard size="md" className="w-full">
                    <div className="p-4 flex flex-col gap-2.5">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                            <div className="flex items-center gap-3">
                                <span className="text-xs font-sans font-bold uppercase tracking-wider text-slate-900">
                                    {t("progressTitle")}
                                </span>
                                <StatusBadge
                                    status={activeJob.status ?? BENCHMARK_JOB_STATUSES.RUNNING}
                                />
                            </div>
                            <div className="flex items-center gap-4 text-xs font-mono text-slate-600 tabular-nums">
                                <span>
                                    {t("tasksCompleted", {
                                        completed: activeJob.completedTasks ?? 0,
                                        total: activeJob.totalTasks ?? 0,
                                    })}
                                </span>
                                <span>
                                    {t("elapsedLabel", {
                                        sec: ((activeJob.elapsedMs ?? 0) / 1000).toFixed(1),
                                    })}
                                </span>
                                <strong className="text-slate-900">
                                    {activeJob.progressPct ?? 0}%
                                </strong>
                            </div>
                        </div>

                        <div className="h-2.5 w-full rounded-full bg-slate-100 overflow-hidden">
                            <div
                                className={`h-full rounded-full transition-[width] duration-300 ${
                                    activeJob.status === BENCHMARK_JOB_STATUSES.FAILED
                                        ? "bg-red-600"
                                        : activeJob.status === BENCHMARK_JOB_STATUSES.CANCELLED
                                          ? "bg-amber-500"
                                          : "bg-emerald-600"
                                }`}
                                style={{
                                    width: `${Math.max(2, activeJob.progressPct ?? 0)}%`,
                                }}
                            />
                        </div>

                        {activeJob.currentStepLabel && (
                            <div className="text-[11px] font-mono text-slate-500">
                                {activeJob.currentStepLabel}
                            </div>
                        )}
                    </div>
                </ChamferCard>
            )}

            {runsQuery.isLoading ? (
                <ChamferCard size="md" className="w-full">
                    <div className="p-5 flex flex-col gap-3">
                        <Skeleton className="h-5 w-48" />
                        <Skeleton className="h-28 w-full" />
                    </div>
                </ChamferCard>
            ) : runsQuery.isError && !activeJob ? (
                <ErrorState
                    title={t("loadErrorTitle")}
                    description={t("loadErrorDesc")}
                    onRetry={() => runsQuery.refetch()}
                />
            ) : !activeJob ? (
                <ChamferCard size="md" className="w-full">
                    <EmptyState
                        as="h2"
                        icon={Activity}
                        title={t("emptyTitle")}
                        description={t("emptyDesc")}
                    />
                </ChamferCard>
            ) : (
                sortedSummaries.length > 0 && (
                    <>
                        <KpiStrip items={kpiItems} columns={4} />
                        <BenchmarkComparisonCharts summaries={sortedSummaries} />
                        <BenchmarkSummaryTable summaries={sortedSummaries} />
                    </>
                )
            )}
        </div>
    );
}
