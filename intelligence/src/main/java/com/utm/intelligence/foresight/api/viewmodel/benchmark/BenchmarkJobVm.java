package com.utm.intelligence.foresight.api.viewmodel.benchmark;

import java.util.List;

public record BenchmarkJobVm(
        String jobId,
        BenchmarkJobStatus status,
        int totalTasks,
        int completedTasks,
        int progressPct,
        String currentStepLabel,
        String startedAt,
        String finishedAt,
        long elapsedMs,
        String errorMessage,
        BenchmarkRunPostVm config,
        List<BenchmarkModeSummaryVm> summaries,
        List<BenchmarkRunItemVm> runs
) {
}
