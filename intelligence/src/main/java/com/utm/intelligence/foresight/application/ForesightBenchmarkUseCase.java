package com.utm.intelligence.foresight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkJobStatus;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkJobVm;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkRunPostVm;
import com.utm.intelligence.foresight.application.ForesightBenchmarkSummaryAssembler.NormalizedBenchmarkConfig;
import com.utm.intelligence.foresight.application.port.BenchmarkScenarioRunner;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.RunMetrics;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.ScenarioParams;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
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

@Service
@Slf4j
public class ForesightBenchmarkUseCase {

    private static final int MAX_HISTORY_JOBS = 10;

    private final BenchmarkScenarioRunner scenarioRunner;
    private final ExecutorService workerPool;
    private final ExecutorService coordinatorExecutor;
    private final AtomicReference<JobState> activeJob = new AtomicReference<>();
    private final Map<String, JobState> jobsById = new ConcurrentHashMap<>();
    private final Deque<JobState> jobHistory = new ConcurrentLinkedDeque<>();

    public ForesightBenchmarkUseCase(BenchmarkScenarioRunner scenarioRunner) {
        this.scenarioRunner = scenarioRunner;
        int workerThreads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));
        this.workerPool = Executors.newFixedThreadPool(workerThreads, daemonThreadFactory("benchmark-worker-"));
        this.coordinatorExecutor = Executors.newSingleThreadExecutor(daemonThreadFactory("benchmark-coord-"));
    }

    public BenchmarkJobVm startRun(BenchmarkRunPostVm request) {
        NormalizedBenchmarkConfig normalized = ForesightBenchmarkSummaryAssembler.validateAndNormalize(request);
        String jobId = UUID.randomUUID().toString();
        int totalTasks = normalized.orderedModes().size() * normalized.seeds();
        JobState state = new JobState(
                jobId,
                normalized,
                totalTasks,
                normalized.orderedModes().getFirst().name() + " (N=" + normalized.uavCount() + ")");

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
        List<ScenarioParams> tasks = ForesightBenchmarkSummaryAssembler.buildTasks(state.normalized);
        CompletionService<RunMetrics> completion = new ExecutorCompletionService<>(workerPool);
        BenchmarkJobStatus terminalStatus = BenchmarkJobStatus.FAILED;
        String terminalError = null;
        try {
            for (ScenarioParams params : tasks) {
                if (state.cancelRequested.get()) {
                    break;
                }
                state.futures.add(completion.submit(() ->
                        scenarioRunner.runSingleScenario(params, state.cancelRequested::get)));
            }
            int submittedCount = state.futures.size();
            for (int i = 0; i < submittedCount; i++) {
                if (state.cancelRequested.get()) break;
                try {
                    Future<RunMetrics> done = completion.take();
                    if (state.cancelRequested.get() || done.isCancelled()) break;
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
                    if (state.cancelRequested.get()) break;
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    throw new IllegalStateException(cause.getMessage(), cause);
                }
            }
            terminalStatus = state.cancelRequested.get()
                    ? BenchmarkJobStatus.CANCELLED : BenchmarkJobStatus.COMPLETED;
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

    private static BenchmarkJobVm toVm(JobState state) {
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
        return ForesightBenchmarkSummaryAssembler.assembleJobVm(
                state.jobId, status, state.totalTasks, completed, currentStepLabel,
                state.startedAt, finishedAt, errorMessage,
                state.normalized.normalizedPostVm(), state.normalized.orderedModes(), snapshot);
    }

    private static ThreadFactory daemonThreadFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }

    private static final class JobState {
        final String jobId;
        final NormalizedBenchmarkConfig normalized;
        final int totalTasks;
        final Instant startedAt = Instant.now();
        final AtomicInteger completedTasks = new AtomicInteger(0);
        final AtomicBoolean cancelRequested = new AtomicBoolean(false);
        final List<RunMetrics> runs = new CopyOnWriteArrayList<>();
        final List<Future<RunMetrics>> futures = new CopyOnWriteArrayList<>();
        volatile BenchmarkJobStatus status = BenchmarkJobStatus.RUNNING;
        volatile String currentStepLabel;
        volatile Instant finishedAt;
        volatile String errorMessage;

        JobState(String jobId, NormalizedBenchmarkConfig normalized, int totalTasks, String initialStepLabel) {
            this.jobId = jobId;
            this.normalized = normalized;
            this.totalTasks = totalTasks;
            this.currentStepLabel = initialStepLabel;
        }
    }
}
