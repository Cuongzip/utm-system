package com.utm.intelligence.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.intelligence.benchmark.BenchmarkConfig.AblationMode;
import com.utm.intelligence.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.intelligence.benchmark.BenchmarkConfig.ScenarioParams;
import com.utm.intelligence.benchmark.BenchmarkScenarioExecutor;
import com.utm.intelligence.viewmodel.benchmark.BenchmarkJobStatus;
import com.utm.intelligence.viewmodel.benchmark.BenchmarkJobVm;
import com.utm.intelligence.viewmodel.benchmark.BenchmarkModeSummaryVm;
import com.utm.intelligence.viewmodel.benchmark.BenchmarkRunItemVm;
import com.utm.intelligence.viewmodel.benchmark.BenchmarkRunPostVm;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.ToDoubleFunction;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

@Service
@Slf4j
public class ForesightBenchmarkService {

    private static final int DEFAULT_DURATION_SEC = 260;
    private static final int DEFAULT_ADSB_COUNT = 2;
    private static final int MAX_HISTORY_JOBS = 10;

    private final ExecutorService workerPool;
    private final ExecutorService coordinatorExecutor;
    private final AtomicReference<JobState> activeJob = new AtomicReference<>();
    private final Map<String, JobState> jobsById = new ConcurrentHashMap<>();
    private final Deque<JobState> jobHistory = new ConcurrentLinkedDeque<>();

    public ForesightBenchmarkService() {
        int workerThreads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        this.workerPool = Executors.newFixedThreadPool(workerThreads, daemonThreadFactory("benchmark-worker-"));
        this.coordinatorExecutor = Executors.newSingleThreadExecutor(daemonThreadFactory("benchmark-coord-"));
    }

    public BenchmarkJobVm startRun(BenchmarkRunPostVm request) {
        if (request == null || request.modes() == null || request.modes().isEmpty()) {
            throw new BadRequestException(MessageCode.INVALID_BENCHMARK_MODE);
        }
        if (request.uavCount() == null || request.uavCount() < 10 || request.uavCount() > 100
                || request.seeds() == null || request.seeds() < 1 || request.seeds() > 10) {
            throw new BadRequestException(MessageCode.INVALID_BENCHMARK_PARAMETERS);
        }
        int uavCount = request.uavCount();
        int seeds = request.seeds();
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

        BenchmarkRunPostVm normalizedConfig = new BenchmarkRunPostVm(
                parsedModes,
                uavCount,
                seeds,
                windSpeedMs,
                windGustMs,
                gpsNoiseSigmaM,
                c2LatencyMaxSec,
                enableDynamicNfz,
                uncertaintyTubeEnabled,
                aStarEnabled);
        NormalizedBenchmarkConfig normalized = new NormalizedBenchmarkConfig(
                uavCount,
                seeds,
                windSpeedMs,
                windGustMs,
                gpsNoiseSigmaM,
                c2LatencyMaxSec,
                enableDynamicNfz,
                uncertaintyTubeEnabled,
                aStarEnabled);

        String jobId = UUID.randomUUID().toString();
        int totalTasks = parsedModes.size() * seeds;
        JobState state = new JobState(
                jobId,
                parsedModes,
                normalizedConfig,
                normalized,
                totalTasks,
                parsedModes.getFirst().name() + " (N=" + uavCount + ")");

        synchronized (this) {
            JobState current = activeJob.get();
            if (current != null && current.status == BenchmarkJobStatus.RUNNING) {
                throw new BadRequestException(MessageCode.BENCHMARK_ALREADY_RUNNING);
            }
            activeJob.set(state);
            jobsById.put(jobId, state);
            jobHistory.addFirst(state);
            while (jobHistory.size() > MAX_HISTORY_JOBS) {
                JobState oldest = jobHistory.peekLast();
                if (oldest == null || oldest == state || oldest.status == BenchmarkJobStatus.RUNNING) {
                    break;
                }
                jobHistory.removeLast();
                jobsById.remove(oldest.jobId);
            }
        }

        coordinatorExecutor.submit(() -> executeJob(state));
        return toVm(state);
    }

    public List<BenchmarkJobVm> listRuns() {
        List<BenchmarkJobVm> list = new ArrayList<>(jobHistory.size());
        for (JobState state : jobHistory) {
            list.add(toVm(state));
        }
        return list;
    }

    public BenchmarkJobVm getRun(String jobId) {
        JobState state = jobsById.get(jobId);
        if (state == null) {
            throw new NotFoundException(MessageCode.BENCHMARK_JOB_NOT_FOUND, "jobId", jobId);
        }
        return toVm(state);
    }

    public BenchmarkJobVm cancelRun(String jobId) {
        JobState state = jobsById.get(jobId);
        if (state == null) {
            throw new NotFoundException(MessageCode.BENCHMARK_JOB_NOT_FOUND, "jobId", jobId);
        }
        if (state.status == BenchmarkJobStatus.RUNNING) {
            state.cancelRequested.set(true);
            for (Future<?> f : state.futures) {
                f.cancel(false);
            }
        }
        return toVm(state);
    }

    @PreDestroy
    public void shutdown() {
        JobState current = activeJob.get();
        if (current != null) {
            current.cancelRequested.set(true);
        }
        coordinatorExecutor.shutdownNow();
        workerPool.shutdownNow();
    }

    private void executeJob(JobState state) {
        List<ScenarioParams> tasks = buildTasks(state);
        CompletionService<RunMetrics> completion = new ExecutorCompletionService<>(workerPool);
        BenchmarkJobStatus terminalStatus = BenchmarkJobStatus.FAILED;
        String terminalError = null;
        try {
            for (ScenarioParams params : tasks) {
                if (state.cancelRequested.get()) {
                    break;
                }
                state.futures.add(completion.submit(() ->
                        BenchmarkScenarioExecutor.runSingleScenario(params, state.cancelRequested::get)));
            }

            int submittedCount = state.futures.size();
            for (int i = 0; i < submittedCount; i++) {
                if (state.cancelRequested.get()) {
                    break;
                }
                try {
                    Future<RunMetrics> done = completion.take();
                    if (state.cancelRequested.get() || done.isCancelled()) {
                        break;
                    }
                    RunMetrics metrics = done.get();
                    if (metrics != null) {
                        synchronized (state) {
                            state.runs.add(metrics);
                            state.completedTasks.incrementAndGet();
                            state.currentStepLabel = metrics.mode().name() + " · #" + metrics.seed();
                        }
                    }
                } catch (CancellationException ignored) {
                    break;
                } catch (ExecutionException ex) {
                    if (state.cancelRequested.get()) {
                        break;
                    }
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    throw new IllegalStateException(cause.getMessage(), cause);
                }
            }

            terminalStatus = state.cancelRequested.get()
                    ? BenchmarkJobStatus.CANCELLED
                    : BenchmarkJobStatus.COMPLETED;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            state.cancelRequested.set(true);
            terminalStatus = BenchmarkJobStatus.CANCELLED;
        } catch (Exception ex) {
            if (state.cancelRequested.get()) {
                terminalStatus = BenchmarkJobStatus.CANCELLED;
            } else {
                log.error("Benchmark job {} failed: {}", state.jobId, ex.getMessage(), ex);
                terminalError = ex.getMessage();
                terminalStatus = BenchmarkJobStatus.FAILED;
            }
        } finally {
            if (state.cancelRequested.get()) {
                for (Future<?> f : state.futures) {
                    f.cancel(true);
                }
            }
            Instant finishedAt = Instant.now();
            synchronized (state) {
                state.currentStepLabel = null;
                state.errorMessage = terminalError;
                state.finishedAt = finishedAt;
                state.status = terminalStatus;
            }
            activeJob.compareAndSet(state, null);
        }
    }

    private List<ScenarioParams> buildTasks(JobState state) {
        NormalizedBenchmarkConfig cfg = state.normalized;
        int c2Min = cfg.c2LatencyMaxSec() == 0 ? 0 : 1;
        List<ScenarioParams> tasks = new ArrayList<>(state.totalTasks);
        for (AblationMode mode : state.orderedModes) {
            for (int s = 1; s <= cfg.seeds(); s++) {
                long seed = 10_000L + s;
                tasks.add(new ScenarioParams(
                        mode,
                        cfg.uavCount(),
                        seed,
                        DEFAULT_DURATION_SEC,
                        cfg.windSpeedMs(),
                        cfg.windGustMs(),
                        cfg.enableDynamicNfz(),
                        DEFAULT_ADSB_COUNT,
                        cfg.gpsNoiseSigmaM(),
                        c2Min,
                        cfg.c2LatencyMaxSec(),
                        cfg.uncertaintyTubeEnabled(),
                        cfg.aStarEnabled(),
                        "ui_quick"));
            }
        }
        return tasks;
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

    private BenchmarkJobVm toVm(JobState state) {
        BenchmarkJobStatus status;
        int completed;
        String currentStepLabel;
        Instant finishedAt;
        String errorMessage;
        List<RunMetrics> snapshot;
        synchronized (state) {
            status = state.status;
            completed = state.completedTasks.get();
            currentStepLabel = state.currentStepLabel;
            finishedAt = state.finishedAt;
            errorMessage = state.errorMessage;
            snapshot = new ArrayList<>(state.runs);
        }

        int total = Math.max(1, state.totalTasks);
        int progressPct = status == BenchmarkJobStatus.COMPLETED
                ? 100
                : Math.min(99, (int) Math.floor((completed * 100.0) / total));

        Instant endInstant = finishedAt != null ? finishedAt : Instant.now();
        long elapsedMs = Math.max(0L, endInstant.toEpochMilli() - state.startedAt.toEpochMilli());

        snapshot.sort(Comparator
                .comparingInt((RunMetrics r) -> r.mode().ordinal())
                .thenComparingLong(RunMetrics::seed));

        Map<AblationMode, List<RunMetrics>> byMode = snapshot.stream()
                .collect(Collectors.groupingBy(RunMetrics::mode));

        List<BenchmarkModeSummaryVm> summaries = new ArrayList<>();
        for (AblationMode mode : state.orderedModes) {
            List<RunMetrics> group = byMode.get(mode);
            if (group == null || group.isEmpty()) {
                continue;
            }
            summaries.add(new BenchmarkModeSummaryVm(
                    mode,
                    group.size(),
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

        List<BenchmarkRunItemVm> items = snapshot.stream()
                .map(r -> new BenchmarkRunItemVm(
                        r.mode(),
                        r.uavCount(),
                        r.seed(),
                        r.nmacCount(),
                        r.losCount(),
                        r.nfzBreachCount(),
                        r.adsbBreachCount(),
                        r.layer1ResolvedCount(),
                        r.acasRaTriggerCount(),
                        r.layer1InterceptionRatePct(),
                        r.meanDelaySec(),
                        r.meanDeltaWh(),
                        r.meanDeltaSocPct(),
                        r.meanExtraDistanceKm(),
                        r.tickLatencyP50Ms(),
                        r.tickLatencyP95Ms(),
                        r.coldLlmLatencyP50Ms(),
                        r.cacheHitRatePct()))
                .toList();

        return new BenchmarkJobVm(
                state.jobId,
                status,
                state.totalTasks,
                completed,
                progressPct,
                currentStepLabel,
                state.startedAt.toString(),
                finishedAt != null ? finishedAt.toString() : null,
                elapsedMs,
                errorMessage,
                state.config,
                summaries,
                items);
    }

    private static double meanInt(List<RunMetrics> list, ToIntFunction<RunMetrics> fn) {
        return list.stream().mapToInt(fn).average().orElse(0.0);
    }

    private static double meanDouble(List<RunMetrics> list, ToDoubleFunction<RunMetrics> fn) {
        return list.stream().mapToDouble(fn).average().orElse(0.0);
    }

    private static ThreadFactory daemonThreadFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }

    private record NormalizedBenchmarkConfig(
            int uavCount,
            int seeds,
            double windSpeedMs,
            double windGustMs,
            double gpsNoiseSigmaM,
            int c2LatencyMaxSec,
            boolean enableDynamicNfz,
            boolean uncertaintyTubeEnabled,
            boolean aStarEnabled
    ) {
    }

    private static final class JobState {
        final String jobId;
        final List<AblationMode> orderedModes;
        final BenchmarkRunPostVm config;
        final NormalizedBenchmarkConfig normalized;
        final int totalTasks;
        final Instant startedAt;
        final AtomicInteger completedTasks = new AtomicInteger(0);
        final AtomicBoolean cancelRequested = new AtomicBoolean(false);
        final List<RunMetrics> runs = new CopyOnWriteArrayList<>();
        final List<Future<RunMetrics>> futures = new CopyOnWriteArrayList<>();
        volatile BenchmarkJobStatus status = BenchmarkJobStatus.RUNNING;
        volatile String currentStepLabel;
        volatile Instant finishedAt;
        volatile String errorMessage;

        JobState(
                String jobId,
                List<AblationMode> orderedModes,
                BenchmarkRunPostVm config,
                NormalizedBenchmarkConfig normalized,
                int totalTasks,
                String initialStepLabel) {
            this.jobId = jobId;
            this.orderedModes = orderedModes;
            this.config = config;
            this.normalized = normalized;
            this.totalTasks = totalTasks;
            this.startedAt = Instant.now();
            this.currentStepLabel = initialStepLabel;
        }
    }
}
