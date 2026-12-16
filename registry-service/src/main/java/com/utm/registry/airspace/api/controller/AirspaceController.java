package com.utm.registry.airspace.api.controller;

import com.utm.registry.airspace.application.AirspaceService;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckBatchResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckBatchVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPathVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckResultVm;
import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneListVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZonePostVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZonePutVm;
import com.utm.registry.airspace.api.viewmodel.zone.AirspaceZoneVm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/airspace")
@RequiredArgsConstructor
@Tag(name = "Airspace & Geofencing Management", description = "Endpoints for managing airspace zones, geofences, no-fly zones, and spatial path validation")
public class AirspaceController {

        private final AirspaceService airspaceService;

        @PostMapping("/check")
        @PreAuthorize("isAuthenticated()")
        @Operation(summary = "Check 3D point airspace compliance", description = "Verify if a 3D coordinate point (lat, lon, alt) violates any active restricted or prohibited airspace zones.")
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "Airspace compliance checked successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AirspaceCheckResultVm.class))),
                        @ApiResponse(responseCode = "400", description = "Invalid request payload", content = @Content),
                        @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
        })
        public ResponseEntity<AirspaceCheckResultVm> checkPoint(@Valid @RequestBody AirspaceCheckVm checkVm) {
                return ResponseEntity.ok(airspaceService.checkPoint(checkVm));
        }

        @PostMapping("/check-batch")
        @PreAuthorize("isAuthenticated()")
        @Operation(summary = "Check a batch of 3D points for airspace compliance", description = "Evaluate up to 500 3D/4D coordinate points against active restricted and prohibited airspace zones in a single request, returning results in input order.")
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "Batch airspace compliance checked successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AirspaceCheckBatchResultVm.class))),
                        @ApiResponse(responseCode = "400", description = "Invalid request payload or batch exceeds 500 points", content = @Content),
                        @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
        })
        public ResponseEntity<AirspaceCheckBatchResultVm> checkPointsBatch(
                        @Valid @RequestBody AirspaceCheckBatchVm batchVm) {
                return ResponseEntity.ok(airspaceService.checkPointsBatch(batchVm));
        }

        @PostMapping("/check-path")
        @PreAuthorize("isAuthenticated()")
        @Operation(summary = "Check flight route polyline for airspace conflicts", description = "Validate a multi-waypoint flight path by sampling points along the trajectory at specified intervals to detect intersecting no-fly zones.")
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "Path verified successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AirspaceCheckPathResultVm.class))),
                        @ApiResponse(responseCode = "400", description = "Invalid request payload", content = @Content),
                        @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
        })
        public ResponseEntity<AirspaceCheckPathResultVm> checkPath(
                        @Valid @RequestBody AirspaceCheckPathVm checkPathVm) {
                return ResponseEntity.ok(airspaceService.checkPath(checkPathVm));
        }

        @GetMapping("/zones")
        @PreAuthorize("isAuthenticated()")
        @Operation(summary = "List all Airspace Zones", description = "Retrieve a paginated and filtered list of active or configured airspace zones and geofences.")
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "Airspace zones retrieved successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AirspaceZoneListVm.class))),
                        @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
        })
        public ResponseEntity<AirspaceZoneListVm> getAllZones(
                        @Parameter(description = "Filter by associated Vertiport Hub ID") @RequestParam(required = false) String hubId,
                        @Parameter(description = "Filter by zone classification (no_fly_zone, restricted, hub_corridor, warning)") @RequestParam(required = false) String zoneType,
                        @Parameter(description = "Filter by operational status (active, inactive)") @RequestParam(required = false) String status,
                        @Parameter(description = "Filter by EUROCAE ED-269 restriction (prohibited, req_authorisation, conditional, no_restriction)") @RequestParam(required = false) String restriction,
                        @Parameter(description = "Filter by EUROCAE ED-269 reason (air_traffic, sensitive, privacy, population, nature, noise, foreign_territory, emergency, other)") @RequestParam(required = false) String reason,
                        @Parameter(description = "Page size limit (default: 20, 0 or negative for unpaged)") @RequestParam(defaultValue = "20") int limit,
                        @Parameter(description = "Offset index (default: 0)") @RequestParam(defaultValue = "0") int offset) {
                return ResponseEntity.ok(airspaceService.getAllZones(hubId, zoneType, status, restriction, reason, limit, offset));
        }

        @PostMapping("/zones")
        @PreAuthorize("hasAnyRole('admin', 'atc')")
        @Operation(summary = "Create a new Airspace Zone / Geofence", description = "Establish a new 3D airspace restriction zone, buffer corridor, or temporary flight restriction. Requires admin or atc role.")
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "201", description = "Airspace zone created successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AirspaceZoneVm.class))),
                        @ApiResponse(responseCode = "400", description = "Invalid request payload or geometry error", content = @Content),
                        @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
                        @ApiResponse(responseCode = "403", description = "Forbidden - Requires admin or atc role", content = @Content),
                        @ApiResponse(responseCode = "409", description = "Airspace zone name already exists", content = @Content)
        })
        public ResponseEntity<AirspaceZoneVm> createZone(@Valid @RequestBody AirspaceZonePostVm postVm) {
                AirspaceZoneVm createdZone = airspaceService.createZone(postVm);
                return ResponseEntity.status(HttpStatus.CREATED).body(createdZone);
        }

        @GetMapping("/zones/{id}")
        @PreAuthorize("isAuthenticated()")
        @Operation(summary = "Get Airspace Zone by ID", description = "Retrieve full spatial geometry, vertical limits, and configuration of an airspace zone.")
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "Airspace zone retrieved successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AirspaceZoneVm.class))),
                        @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
                        @ApiResponse(responseCode = "404", description = "Airspace zone not found", content = @Content)
        })
        public ResponseEntity<AirspaceZoneVm> getZoneById(
                        @Parameter(description = "Unique UUID identifier of the airspace zone", example = "zone-sgn-palace-01") @PathVariable String id) {
                return ResponseEntity.ok(airspaceService.getZoneById(id));
        }

        @PutMapping("/zones/{id}")
        @PreAuthorize("hasAnyRole('admin', 'atc')")
        @Operation(summary = "Update Airspace Zone", description = "Update spatial boundary coordinates, altitude envelope, or status of an existing airspace zone. Requires admin or atc role.")
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "Airspace zone updated successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = AirspaceZoneVm.class))),
                        @ApiResponse(responseCode = "400", description = "Invalid request payload or geometry error", content = @Content),
                        @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
                        @ApiResponse(responseCode = "403", description = "Forbidden - Requires admin or atc role", content = @Content),
                        @ApiResponse(responseCode = "404", description = "Airspace zone not found", content = @Content),
                        @ApiResponse(responseCode = "409", description = "Airspace zone name already exists", content = @Content)
        })
        public ResponseEntity<AirspaceZoneVm> updateZone(
                        @Parameter(description = "Unique UUID identifier of the airspace zone", example = "zone-sgn-palace-01") @PathVariable String id,
                        @Valid @RequestBody AirspaceZonePutVm putVm) {
                return ResponseEntity.ok(airspaceService.updateZone(id, putVm));
        }

        @DeleteMapping("/zones/{id}")
        @PreAuthorize("hasRole('admin')")
        @Operation(summary = "Deactivate Airspace Zone", description = "Soft delete an airspace zone or geofence restriction by marking its status as inactive. Requires admin role.")
        @ApiResponses(value = {
                        @ApiResponse(responseCode = "200", description = "Airspace zone deactivated successfully", content = @Content),
                        @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
                        @ApiResponse(responseCode = "403", description = "Forbidden - Admin role required", content = @Content),
                        @ApiResponse(responseCode = "404", description = "Airspace zone not found", content = @Content)
        })
        public ResponseEntity<Map<String, String>> deleteZone(
                        @Parameter(description = "Unique UUID identifier of the airspace zone", example = "zone-sgn-palace-01") @PathVariable String id) {
                airspaceService.deleteZone(id);
                return ResponseEntity.ok(Map.of("message", "Airspace zone deactivated successfully"));
        }
}

