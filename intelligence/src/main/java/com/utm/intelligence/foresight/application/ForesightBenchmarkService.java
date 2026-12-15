package com.utm.intelligence.foresight.application;

import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkJobVm;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkRunPostVm;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ForesightBenchmarkService {

    private final ForesightBenchmarkUseCase benchmarkUseCase;

    public ForesightBenchmarkService(ForesightBenchmarkUseCase benchmarkUseCase) {
        this.benchmarkUseCase = benchmarkUseCase;
    }

    public BenchmarkJobVm startRun(BenchmarkRunPostVm request) {
        return benchmarkUseCase.startRun(request);
    }

    public List<BenchmarkJobVm> listRuns() {
        return benchmarkUseCase.listRuns();
    }

    public BenchmarkJobVm getRun(String jobId) {
        return benchmarkUseCase.getRun(jobId);
    }

    public BenchmarkJobVm cancelRun(String jobId) {
        return benchmarkUseCase.cancelRun(jobId);
    }

    public void shutdown() {
        benchmarkUseCase.shutdown();
    }
}
