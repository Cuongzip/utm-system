package com.utm.intelligence.controller;

import com.utm.intelligence.service.ForesightService;
import com.utm.intelligence.viewmodel.foresight.DemoStateVm;
import com.utm.intelligence.viewmodel.foresight.DirectorAdviceVm;
import com.utm.intelligence.viewmodel.foresight.ForesightAdvisePostVm;
import com.utm.intelligence.viewmodel.foresight.ForesightApplyPostVm;
import com.utm.intelligence.viewmodel.foresight.ForesightAutoConfigPostVm;
import com.utm.intelligence.viewmodel.foresight.ForesightAutoConfigVm;
import com.utm.intelligence.viewmodel.foresight.ForesightSimulatePostVm;
import com.utm.intelligence.viewmodel.foresight.ForesightTimelineVm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/foresight")
@RequiredArgsConstructor
@Tag(name = "4D Foresight Deconfliction", description = "Look-ahead 4D CPA prediction, Air Traffic Director maneuver options, and preview simulation")
public class ForesightController {

    private final ForesightService foresightService;

    @GetMapping("/predict")
    @Operation(summary = "Predict airspace trajectories N seconds ahead and surface CPA conflicts")
    public ResponseEntity<ForesightTimelineVm> predict(
            @RequestParam(required = false) Integer horizon,
            @RequestParam(required = false) Integer step) {
        return ResponseEntity.ok(foresightService.predict(horizon, step, List.of()));
    }

    @PostMapping("/advise")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'operator', 'pilot')")
    @Operation(summary = "Air Traffic Director: 4 ranked resolution options (speed / hold / altitude / lateral)")
    public ResponseEntity<DirectorAdviceVm> advise(
            @Valid @RequestBody(required = false) ForesightAdvisePostVm postVm) {
        return ResponseEntity.ok(foresightService.advise(postVm != null ? postVm.conflict() : null));
    }

    @PostMapping("/simulate-resolution")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'operator', 'pilot')")
    @Operation(summary = "Preview re-prediction with candidate resolution maneuvers applied")
    public ResponseEntity<ForesightTimelineVm> simulateResolution(
            @Valid @RequestBody(required = false) ForesightSimulatePostVm postVm) {
        return ResponseEntity.ok(foresightService.predict(
                postVm != null ? postVm.horizon() : null,
                postVm != null ? postVm.step() : null,
                postVm != null && postVm.maneuvers() != null ? postVm.maneuvers() : List.of()));
    }

    @PostMapping("/apply-resolution")
    @PreAuthorize("hasAnyRole('pilot', 'hub_operator', 'atc', 'admin')")
    @Operation(summary = "Apply chosen deconfliction maneuver to live flight/simulation and return updated 4D timeline")
    public ResponseEntity<ForesightTimelineVm> applyResolution(
            @Valid @RequestBody(required = false) ForesightApplyPostVm postVm) {
        return ResponseEntity.ok(foresightService.applyResolution(postVm));
    }

    @PostMapping("/demo/start")
    @PreAuthorize("hasAnyRole('pilot', 'hub_operator', 'atc', 'admin')")
    @Operation(summary = "Activate scripted Vietnam converging-drone conflict scenario")
    public ResponseEntity<DemoStateVm> startDemo() {
        return ResponseEntity.ok(foresightService.startDemo());
    }

    @PostMapping("/demo/reset")
    @PreAuthorize("hasAnyRole('pilot', 'hub_operator', 'atc', 'admin')")
    @Operation(summary = "Clear scripted demo conflict scenario")
    public ResponseEntity<DemoStateVm> resetDemo() {
        return ResponseEntity.ok(foresightService.resetDemo());
    }

    @PostMapping("/auto-resolve-config")
    @PreAuthorize("hasAnyRole('pilot', 'hub_operator', 'atc', 'admin')")
    @Operation(summary = "Toggle autonomous 4D Foresight deconfliction watchdog")
    public ResponseEntity<ForesightAutoConfigVm> setAutoResolveConfig(
            @Valid @RequestBody(required = false) ForesightAutoConfigPostVm postVm) {
        boolean enabled = postVm == null || postVm.enabled();
        return ResponseEntity.ok(foresightService.setAutoResolveEnabled(enabled));
    }
}
