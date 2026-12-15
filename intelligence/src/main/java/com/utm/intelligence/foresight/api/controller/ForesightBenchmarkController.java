package com.utm.intelligence.foresight.api.controller;

import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkJobVm;
import com.utm.intelligence.foresight.api.viewmodel.benchmark.BenchmarkRunPostVm;
import com.utm.intelligence.foresight.application.ForesightBenchmarkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/foresight/benchmark")
@RequiredArgsConstructor
@Tag(name = "4D Foresight Benchmark", description = "Interactive headless Monte Carlo benchmark runner for 4D Foresight evaluation")
public class ForesightBenchmarkController {

    private final ForesightBenchmarkService benchmarkService;

    @PostMapping("/runs")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator')")
    @Operation(summary = "Launch an asynchronous headless Monte Carlo benchmark run")
    public ResponseEntity<BenchmarkJobVm> startRun(@Valid @RequestBody BenchmarkRunPostVm request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(benchmarkService.startRun(request));
    }

    @GetMapping("/runs")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "List recent benchmark runs")
    public ResponseEntity<List<BenchmarkJobVm>> listRuns() {
        return ResponseEntity.ok(benchmarkService.listRuns());
    }

    @GetMapping("/runs/{jobId}")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Get status, progress, and aggregated metrics of a benchmark run")
    public ResponseEntity<BenchmarkJobVm> getRun(@PathVariable String jobId) {
        return ResponseEntity.ok(benchmarkService.getRun(jobId));
    }

    @PostMapping("/runs/{jobId}/cancel")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator')")
    @Operation(summary = "Cancel a running benchmark job")
    public ResponseEntity<BenchmarkJobVm> cancelRun(@PathVariable String jobId) {
        return ResponseEntity.ok(benchmarkService.cancelRun(jobId));
    }
}
