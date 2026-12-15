package com.utm.externalais.weather.api.controller;

import com.utm.externalais.weather.api.viewmodel.notam.NotamFeedVm;
import com.utm.externalais.weather.application.AirspaceFeedUseCase;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notam")
@RequiredArgsConstructor
@Tag(name = "NOTAM", description = "Active aeronautical Notices to Air Missions")
public class NotamController {

    private final AirspaceFeedUseCase airspaceFeedUseCase;

    @GetMapping
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Get active NOTAMs for FIRs and aerodromes")
    public ResponseEntity<NotamFeedVm> getNotams(
            @RequestParam(required = false) String icaos,
            @RequestParam(required = false) Boolean uasTfrOnly,
            @RequestParam(required = false) String notamClass,
            @RequestParam(required = false) Integer minAltFt,
            @RequestParam(required = false) Integer maxAltFt) {
        return ResponseEntity.ok(airspaceFeedUseCase.getNotams(icaos, uasTfrOnly, notamClass, minAltFt, maxAltFt));
    }
}
