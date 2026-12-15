package com.utm.intelligence.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.intelligence.IntelligenceTestAssembler;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkJobStatus;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkJobVm;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkModeSummaryVm;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkRunPostVm;
import com.utm.intelligence.foresight.application.ForesightBenchmarkService;
import com.utm.intelligence.foresight.domain.benchmark.BenchmarkConfig.AblationMode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Unit Tests: Async Foresight Benchmark Service")
class ForesightBenchmarkServiceTest {

    private ForesightBenchmarkService benchmarkService;

    @BeforeEach
    void setUp() {
        benchmarkService = IntelligenceTestAssembler.benchmarkService();
    }

    @AfterEach
    void tearDown() {
        benchmarkService.shutdown();
    }

    @Test
    @DisplayName("startRun executes deterministic and baseline scenarios to COMPLETED with aggregated metrics")
    void startRun_validRequest_completesWithAggregatedSummaries() throws InterruptedException {
        BenchmarkRunPostVm request = new BenchmarkRunPostVm(
                List.of(AblationMode.BASELINE, AblationMode.TWO_LAYER_DETERMINISTIC),
                10,
                1,
                8.0,
                12.0,
                2.0,
                2,
                true,
                true,
                true);

        BenchmarkJobVm initial = benchmarkService.startRun(request);
        assertThat(initial.jobId()).isNotBlank();
        assertThat(initial.totalTasks()).isEqualTo(2);

        BenchmarkJobVm finished = awaitTerminalState(initial.jobId(), Duration.ofSeconds(30));

        assertThat(finished.status()).isEqualTo(BenchmarkJobStatus.COMPLETED);
        assertThat(finished.completedTasks()).isEqualTo(2);
        assertThat(finished.progressPct()).isEqualTo(100);
        assertThat(finished.currentStepLabel()).isNull();
        assertThat(finished.summaries()).hasSize(2);
        assertThat(finished.runs()).hasSize(2);
        assertThat(finished.finishedAt()).isNotBlank();

        BenchmarkModeSummaryVm baseline = finished.summaries().stream()
                .filter(s -> s.mode() == AblationMode.BASELINE)
                .findFirst()
                .orElseThrow();
        BenchmarkModeSummaryVm twoLayer = finished.summaries().stream()
                .filter(s -> s.mode() == AblationMode.TWO_LAYER_DETERMINISTIC)
                .findFirst()
                .orElseThrow();

        assertThat(baseline.completedSeeds()).isEqualTo(1);
        assertThat(twoLayer.completedSeeds()).isEqualTo(1);
        assertThat(twoLayer.meanNmac()).isLessThanOrEqualTo(baseline.meanNmac());
        assertThat(benchmarkService.listRuns()).isNotEmpty();
        assertThat(benchmarkService.listRuns().getFirst().jobId()).isEqualTo(initial.jobId());
    }

    @Test
    @DisplayName("startRun rejects null or empty mode list with BadRequestException")
    void startRun_invalidModes_throwsBadRequestException() {
        BenchmarkRunPostVm nullModeRequest = new BenchmarkRunPostVm(
                Collections.singletonList(null),
                10,
                1,
                8.0,
                12.0,
                2.0,
                2,
                true,
                true,
                true);

        assertThatThrownBy(() -> benchmarkService.startRun(nullModeRequest))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo(MessageCode.INVALID_BENCHMARK_MODE);

        BenchmarkRunPostVm outOfRangeDensity = new BenchmarkRunPostVm(
                List.of(AblationMode.BASELINE),
                200,
                1,
                8.0,
                12.0,
                2.0,
                2,
                true,
                true,
                true);

        assertThatThrownBy(() -> benchmarkService.startRun(outOfRangeDensity))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo(MessageCode.INVALID_BENCHMARK_PARAMETERS);
    }

    @Test
    @DisplayName("getRun throws NotFoundException for nonexistent jobId")
    void getRun_unknownJobId_throwsNotFoundException() {
        assertThatThrownBy(() -> benchmarkService.getRun("non-existent-job-id"))
                .isInstanceOf(NotFoundException.class)
                .extracting(ex -> ((NotFoundException) ex).getErrorCode())
                .isEqualTo(MessageCode.BENCHMARK_JOB_NOT_FOUND);
    }

    @Test
    @DisplayName("startRun rejects overlapping job and cancelRun transitions running job to CANCELLED")
    void startRun_concurrentAndCancel_rejectsSecondAndCancelsFirst() throws InterruptedException {
        BenchmarkRunPostVm heavyRequest = new BenchmarkRunPostVm(
                List.of(AblationMode.TWO_LAYER_DETERMINISTIC, AblationMode.TWO_LAYER_HYBRID_AI),
                50,
                3,
                8.0,
                12.0,
                3.0,
                2,
                true,
                true,
                true);

        BenchmarkJobVm first = benchmarkService.startRun(heavyRequest);

        assertThatThrownBy(() -> benchmarkService.startRun(heavyRequest))
                .isInstanceOf(BadRequestException.class)
                .extracting(ex -> ((BadRequestException) ex).getErrorCode())
                .isEqualTo(MessageCode.BENCHMARK_ALREADY_RUNNING);

        BenchmarkJobVm cancelAck = benchmarkService.cancelRun(first.jobId());
        assertThat(cancelAck.jobId()).isEqualTo(first.jobId());

        BenchmarkJobVm terminal = awaitTerminalState(first.jobId(), Duration.ofSeconds(20));
        assertThat(terminal.status()).isEqualTo(BenchmarkJobStatus.CANCELLED);
        assertThat(terminal.currentStepLabel()).isNull();
        assertThat(terminal.finishedAt()).isNotBlank();
    }

    private BenchmarkJobVm awaitTerminalState(String jobId, Duration timeout) throws InterruptedException {
        long deadlineNanos = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadlineNanos) {
            BenchmarkJobVm current = benchmarkService.getRun(jobId);
            if (current.status() != BenchmarkJobStatus.RUNNING) {
                return current;
            }
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(50));
            if (Thread.interrupted()) {
                throw new InterruptedException("Interrupted while awaiting benchmark completion");
            }
        }
        return benchmarkService.getRun(jobId);
    }
}
