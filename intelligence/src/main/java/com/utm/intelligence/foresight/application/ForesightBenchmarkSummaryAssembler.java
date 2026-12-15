package com.utm.intelligence.foresight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkJobStatus;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkJobVm;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkModeSummaryVm;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkRunItemVm;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkRunPostVm;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.AblationMode;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.ScenarioParams;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

public final class ForesightBenchmarkSummaryAssembler {

    private static final int DEFAULT_DURATION_SEC = 260;
    private static final int DEFAULT_ADSB_COUNT = 2;

    public record NormalizedBenchmarkConfig(
            List<AblationMode> orderedModes,
            BenchmarkRunPostVm normalizedPostVm,
            int uavCount,
            int seeds,
            double windSpeedMs,
            double windGustMs,
            double gpsNoiseSigmaM,
            int c2LatencyMaxSec,
            boolean enableDynamicNfz,
            boolean uncertaintyTubeEnabled,
            boolean aStarEnabled) {
    }

    private ForesightBenchmarkSummaryAssembler() {
    }

    public static NormalizedBenchmarkConfig validateAndNormalize(BenchmarkRunPostVm request) {
        if (request == null || request.modes() == null || request.modes().isEmpty()) {
            throw new BadRequestException(MessageCode.INVALID_BENCHMARK_MODE);
        }
        if (request.uavCount() == null || request.uavCount() < 10 || request.uavCount() > 100
                || request.seeds() == null || request.seeds() < 1 || request.seeds() > 10) {
            throw new BadRequestException(MessageCode.INVALID_BENCHMARK_PARAMETERS);
        }
        List<AblationMode> parsedModes = deduplicateModes(request.modes());
        double windSpeedMs = request.windSpeedMs() != null ? request.windSpeedMs() : 8.0;
        double windGustMs = request.windGustMs() != null
                ? Math.max(windSpeedMs, request.windGustMs())
                : Math.max(windSpeedMs, 12.0);
        double gpsNoiseSigmaM = request.gpsNoiseSigmaM() != null ? request.gpsNoiseSigmaM() : 3.0;
        int c2LatencyMaxSec = request.c2LatencyMaxSec() != null ? request.c2LatencyMaxSec() : 2;
        boolean enableDynamicNfz = request.enableDynamicNfz() == null || request.enableDynamicNfz();
        boolean uncertaintyTubeEnabled = request.uncertaintyTubeEnabled() == null || request.uncertaintyTubeEnabled();
        boolean aStarEnabled = request.aStarEnabled() == null || request.aStarEnabled();

        BenchmarkRunPostVm normalizedVm = new BenchmarkRunPostVm(
                parsedModes, request.uavCount(), request.seeds(), windSpeedMs, windGustMs, gpsNoiseSigmaM,
                c2LatencyMaxSec, enableDynamicNfz, uncertaintyTubeEnabled, aStarEnabled);
        return new NormalizedBenchmarkConfig(
                parsedModes, normalizedVm, request.uavCount(), request.seeds(), windSpeedMs, windGustMs,
                gpsNoiseSigmaM, c2LatencyMaxSec, enableDynamicNfz, uncertaintyTubeEnabled, aStarEnabled);
    }

    public static List<ScenarioParams> buildTasks(NormalizedBenchmarkConfig cfg) {
        int c2Min = cfg.c2LatencyMaxSec() == 0 ? 0 : 1;
        List<ScenarioParams> tasks = new ArrayList<>(cfg.orderedModes().size() * cfg.seeds());
        for (AblationMode mode : cfg.orderedModes()) {
            for (int s = 1; s <= cfg.seeds(); s++) {
                tasks.add(new ScenarioParams(
                        mode, cfg.uavCount(), 10_000L + s, DEFAULT_DURATION_SEC,
                        cfg.windSpeedMs(), cfg.windGustMs(), cfg.enableDynamicNfz(),
                        DEFAULT_ADSB_COUNT, cfg.gpsNoiseSigmaM(), c2Min, cfg.c2LatencyMaxSec(),
                        cfg.uncertaintyTubeEnabled(), cfg.aStarEnabled(), "ui_quick"));
            }
        }
        return tasks;
    }

    public static BenchmarkJobVm assembleJobVm(
            String jobId,
            BenchmarkJobStatus status,
            int totalTasks,
            int completed,
            String currentStepLabel,
            Instant startedAt,
            Instant finishedAt,
            String errorMessage,
            BenchmarkRunPostVm config,
            List<AblationMode> orderedModes,
            List<RunMetrics> snapshot) {
        int total = Math.max(1, totalTasks);
        int progressPct = status == BenchmarkJobStatus.COMPLETED
                ? 100
                : Math.min(99, (int) Math.floor((completed * 100.0) / total));

        Instant endInstant = finishedAt != null ? finishedAt : Instant.now();
        long elapsedMs = Math.max(0L, endInstant.toEpochMilli() - startedAt.toEpochMilli());

        List<RunMetrics> sorted = new ArrayList<>(snapshot);
        sorted.sort(Comparator
                .comparingInt((RunMetrics r) -> r.mode().ordinal())
                .thenComparingLong(RunMetrics::seed));

        Map<AblationMode, List<RunMetrics>> byMode = sorted.stream()
                .collect(Collectors.groupingBy(RunMetrics::mode));

        List<BenchmarkModeSummaryVm> summaries = new ArrayList<>();
        for (AblationMode mode : orderedModes) {
            List<RunMetrics> group = byMode.get(mode);
            if (group == null || group.isEmpty()) continue;
            summaries.add(new BenchmarkModeSummaryVm(
                    mode, group.size(),
                    meanInt(group, RunMetrics::nmacCount),
                    meanInt(group, RunMetrics::losCount),
                    meanInt(group, RunMetrics::nfzBreachCount),
                    meanInt(group, RunMetrics::adsbBreachCount),
                    meanInt(group, RunMetrics::layer1ResolvedCount),
                    meanInt(group, RunMetrics::acasRaTriggerCount),
                    meanDouble(group, RunMetrics::layer1InterceptionRatePct),
                    meanDouble(group, RunMetrics::meanDelaySec),
                    meanDouble(group, RunMetrics::meanDeltaWh),
                    meanDouble(group, RunMetrics::meanDeltaSocPct),
                    meanDouble(group, r -> r.meanExtraDistanceKm() * 1000.0),
                    meanDouble(group, RunMetrics::tickLatencyP50Ms),
                    meanDouble(group, RunMetrics::tickLatencyP95Ms),
                    meanDouble(group, RunMetrics::coldLlmLatencyP50Ms),
                    meanDouble(group, RunMetrics::cacheHitRatePct)));
        }

        List<BenchmarkRunItemVm> items = sorted.stream()
                .map(r -> new BenchmarkRunItemVm(
                        r.mode(), r.uavCount(), r.seed(), r.nmacCount(), r.losCount(),
                        r.nfzBreachCount(), r.adsbBreachCount(), r.layer1ResolvedCount(),
                        r.acasRaTriggerCount(), r.layer1InterceptionRatePct(), r.meanDelaySec(),
                        r.meanDeltaWh(), r.meanDeltaSocPct(), r.meanExtraDistanceKm(),
                        r.tickLatencyP50Ms(), r.tickLatencyP95Ms(), r.coldLlmLatencyP50Ms(),
                        r.cacheHitRatePct()))
                .toList();

        return new BenchmarkJobVm(
                jobId, status, totalTasks, completed, progressPct, currentStepLabel,
                startedAt.toString(), finishedAt != null ? finishedAt.toString() : null,
                elapsedMs, errorMessage, config, summaries, items);
    }

    private static List<AblationMode> deduplicateModes(List<AblationMode> rawModes) {
        Set<AblationMode> modes = new LinkedHashSet<>();
        for (AblationMode mode : rawModes) {
            if (mode == null) {
                throw new BadRequestException(MessageCode.INVALID_BENCHMARK_MODE);
            }
            modes.add(mode);
        }
        if (modes.isEmpty()) {
            throw new BadRequestException(MessageCode.INVALID_BENCHMARK_MODE);
        }
        return List.copyOf(modes);
    }

    private static double meanInt(List<RunMetrics> list, ToIntFunction<RunMetrics> fn) {
        return list.stream().mapToInt(fn).average().orElse(0.0);
    }

    private static double meanDouble(List<RunMetrics> list, ToDoubleFunction<RunMetrics> fn) {
        return list.stream().mapToDouble(fn).average().orElse(0.0);
    }
}
