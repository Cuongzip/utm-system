package com.utm.intelligence.demo.api.controller;

import com.utm.intelligence.demo.api.viewmodel.DemoStateVm;
import com.utm.intelligence.demo.application.ForesightDemoLauncherUseCase;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/foresight/demo")
@RequiredArgsConstructor
@Tag(name = "4D Foresight Demo", description = "Scripted Vietnam converging-drone conflict demonstration controls")
public class ForesightDemoController {

    private final ForesightDemoLauncherUseCase demoLauncherUseCase;

    @PostMapping("/start")
    @PreAuthorize("hasAnyRole('pilot', 'hub_operator', 'atc', 'admin')")
    @Operation(summary = "Activate scripted Vietnam converging-drone conflict scenario")
    public ResponseEntity<DemoStateVm> startDemo() {
        return ResponseEntity.ok(demoLauncherUseCase.startDemo());
    }

    @PostMapping("/reset")
    @PreAuthorize("hasAnyRole('pilot', 'hub_operator', 'atc', 'admin')")
    @Operation(summary = "Clear scripted demo conflict scenario")
    public ResponseEntity<DemoStateVm> resetDemo() {
        return ResponseEntity.ok(demoLauncherUseCase.resetDemo());
    }
}
