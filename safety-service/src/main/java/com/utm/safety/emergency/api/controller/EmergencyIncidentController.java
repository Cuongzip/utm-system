package com.utm.safety.emergency.api.controller;

import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.application.DecisionEngineService;
import com.utm.safety.emergency.application.EmergencyIncidentService;
import com.utm.safety.emergency.api.viewmodel.incident.ConfirmIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.IncidentPageVm;
import com.utm.safety.emergency.api.viewmodel.incident.PendingConfirmationVm;
import com.utm.safety.emergency.api.viewmodel.incident.ResolveIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.RootCauseVm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.ZonedDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/emergency/incidents")
@Tag(name = "Emergency Incidents", description = "Endpoints for managing emergency incidents and failsafe decision confirmations")
@RequiredArgsConstructor
public class EmergencyIncidentController {

    private final EmergencyIncidentService incidentService;
    private final DecisionEngineService decisionEngine;

    @GetMapping
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Search and filter emergency incidents with pagination")
    public ResponseEntity<IncidentPageVm> getIncidents(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) EmergencySeverity severity,
            @RequestParam(required = false) EmergencyType type,
            @RequestParam(required = false) String droneId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) ZonedDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) ZonedDateTime to,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return ResponseEntity
                .ok(incidentService.searchIncidents(status, severity, type, droneId, from, to, limit, offset));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Report and ingest a new emergency incident from flight watchdog or telemetry")
    public ResponseEntity<EmergencyIncidentVm> createIncident(
            @Valid @RequestBody EmergencyIncidentPostVm postVm,
            @AuthenticationPrincipal Jwt jwt) {
        String reportedBy = jwt != null ? jwt.getSubject() : "system";
        EmergencyIncidentVm created = incidentService.createIncident(postVm, reportedBy);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/active")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Get all active, pending, executing, and escalated incidents for map radar")
    public ResponseEntity<List<EmergencyIncidentVm>> getActiveIncidents() {
        return ResponseEntity.ok(incidentService.getActiveIncidents());
    }

    @GetMapping("/pending")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Get incidents currently in countdown queue waiting for operator confirmation")
    public ResponseEntity<List<PendingConfirmationVm>> getPendingConfirmations() {
        return ResponseEntity.ok(decisionEngine.getPendingConfirmations());
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Get incident details and event timeline by ID")
    public ResponseEntity<EmergencyIncidentVm> getIncident(@PathVariable String id) {
        return ResponseEntity.ok(incidentService.getIncidentById(id));
    }

    @PostMapping("/{id}/confirm")
    @PreAuthorize("hasAnyRole('pilot', 'atc', 'admin')")
    @Operation(summary = "Operator confirm or reject emergency failsafe action")
    public ResponseEntity<EmergencyIncidentVm> confirmIncident(
            @PathVariable String id,
            @Valid @RequestBody ConfirmIncidentVm body,
            @AuthenticationPrincipal Jwt jwt) {
        String userId = jwt != null ? jwt.getSubject() : "operator";
        return ResponseEntity.ok(decisionEngine.confirmAction(id, body.approved(), userId));
    }

    @PostMapping("/{id}/resolve")
    @PreAuthorize("hasAnyRole('pilot', 'atc', 'admin')")
    @Operation(summary = "Manually resolve an active, pending, executing, or escalated emergency incident")
    public ResponseEntity<EmergencyIncidentVm> resolveIncident(
            @PathVariable String id,
            @Valid @RequestBody(required = false) ResolveIncidentVm body,
            @AuthenticationPrincipal Jwt jwt) {
        String userId = jwt != null ? jwt.getSubject() : "operator";
        String notes = body != null ? body.resolutionNotes() : null;
        return ResponseEntity.ok(incidentService.resolveIncident(id, userId, notes));
    }

    @PostMapping("/resolve-by-conflict/{conflictId}")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(operationId = "resolveIncidentsByConflict", summary = "Auto-resolve open emergency incidents linked to a conflict")
    public ResponseEntity<java.util.Map<String, Object>> resolveByConflict(
            @PathVariable String conflictId,
            @Valid @RequestBody(required = false) ResolveIncidentVm body) {
        String notes = body != null ? body.resolutionNotes() : null;
        int resolvedCount = incidentService.resolveIncidentsByConflict(conflictId, notes);
        return ResponseEntity.ok(java.util.Map.of("conflictId", conflictId, "resolvedCount", resolvedCount));
    }

    @PutMapping("/{id}/root-cause")
    @PreAuthorize("hasAnyRole('atc', 'admin')")
    @Operation(summary = "Update post-incident investigation root cause analysis")
    public ResponseEntity<EmergencyIncidentVm> updateRootCause(
            @PathVariable String id,
            @Valid @RequestBody RootCauseVm body) {
        return ResponseEntity.ok(incidentService.updateRootCause(id, body));
    }
}
