package com.utm.intelligence.ai.api.controller;

import com.utm.intelligence.ai.api.viewmodel.briefing.FlightAssessmentVm;
import com.utm.intelligence.ai.api.viewmodel.briefing.FlightBriefingVm;
import com.utm.intelligence.ai.application.BriefingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/briefing")
@RequiredArgsConstructor
@Tag(name = "Pre-Flight Briefing", description = "Consolidated weather, airspace, ADS-B traffic, NOTAM briefing and AI authorization assessment")
public class BriefingController {

    private final BriefingService briefingService;

    @GetMapping("/flight/{id}")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Consolidated pre-flight briefing (weather + airspace + traffic + NOTAM)")
    public ResponseEntity<FlightBriefingVm> getFlightBriefing(@PathVariable String id) {
        return ResponseEntity.ok(briefingService.getFlightBriefing(id));
    }

    @GetMapping("/flight/{id}/assess")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "AI / deterministic pre-flight authorization assessment (GO / GO_WITH_CONDITIONS / NO_GO)")
    public ResponseEntity<FlightAssessmentVm> assessFlight(@PathVariable String id) {
        return ResponseEntity.ok(briefingService.assessFlight(id));
    }
}
