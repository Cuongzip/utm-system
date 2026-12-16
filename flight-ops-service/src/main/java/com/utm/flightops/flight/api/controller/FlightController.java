package com.utm.flightops.flight.api.controller;

import com.utm.flightops.flight.application.FlightService;
import com.utm.flightops.flight.api.viewmodel.flight.FlightAbortVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightBatchLookupVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightContingencyActionVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightDivertPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightListVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPutVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightRejectVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightRthPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.api.viewmodel.flight.SoraAssessmentVm;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.ZonedDateTime;

@RestController
@RequestMapping("/api/v1/flights")
@RequiredArgsConstructor
@Tag(name = "Flights & Flight Plans", description = "Endpoints for managing flights and flight plans")
public class FlightController {

    private final FlightService flightService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get paginated flight plans", description = "Get list of flights filtered by status, authorizationStatus, pilotId, or droneId with pagination")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "List of flights retrieved successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightListVm.class)
                    )
            ),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
    })
    public ResponseEntity<FlightListVm> getFlights(
            @Parameter(description = "Filter by flight status (e.g., scheduled, active, completed, cancelled, aborted)")
            @RequestParam(required = false) String status,
            @Parameter(description = "Filter by authorization status (pending, approved, rejected)")
            @RequestParam(required = false) String authorizationStatus,
            @Parameter(description = "Filter by pilot ID")
            @RequestParam(required = false) String pilotId,
            @Parameter(description = "Filter by assigned drone ID")
            @RequestParam(required = false) String droneId,
            @Parameter(description = "Filter by mission execution ID")
            @RequestParam(required = false) String executionId,
            @Parameter(description = "Filter by departure OR arrival Hub ID")
            @RequestParam(required = false) String hubId,
            @Parameter(description = "Filter by flight type (delivery, inspection, surveillance, training, test, repositioning)")
            @RequestParam(required = false) String flightType,
            @Parameter(description = "Filter flights with scheduledDeparture >= from (ISO-8601 date-time)")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) ZonedDateTime from,
            @Parameter(description = "Filter flights with scheduledDeparture <= to (ISO-8601 date-time)")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) ZonedDateTime to,
            @Parameter(description = "Page size limit (default: 20, 0 or negative for unpaged)")
            @RequestParam(defaultValue = "20") int limit,
            @Parameter(description = "Offset index (default: 0)")
            @RequestParam(defaultValue = "0") int offset
    ) {
        return ResponseEntity.ok(flightService.getFlights(
                status, authorizationStatus, pilotId, droneId, executionId, hubId, flightType, from, to, limit, offset));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('pilot', 'admin', 'hub_operator')")
    @Operation(summary = "Create a new flight plan", description = "Register a new flight plan with scheduled status and pending authorization")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "201",
                    description = "Flight plan created successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightVm.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Invalid request payload or drone unavailable", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content)
    })
    public ResponseEntity<FlightVm> createFlight(@Valid @RequestBody FlightPostVm flightPostVm) {
        return ResponseEntity.status(HttpStatus.CREATED).body(flightService.createFlight(flightPostVm));
    }

    @PostMapping(value = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Batch lookup flights by IDs", description = "Retrieve up to 200 flight plans by UUID in a single request, preserving requested order and omitting unknown IDs")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Flights retrieved successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = FlightListVm.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request payload or batch exceeds 200 IDs", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
    })
    public ResponseEntity<FlightListVm> getFlightsByIds(@Valid @RequestBody FlightBatchLookupVm request) {
        return ResponseEntity.ok(flightService.getFlightsByIds(request.ids()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get flight plan by ID", description = "Retrieve full flight profile including planned and actual GeoJSON routes")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Flight details retrieved successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightVm.class)
                    )
            ),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public ResponseEntity<FlightVm> getFlightById(
            @Parameter(description = "Unique UUID identifier of the flight", example = "550e8400-e29b-41d4-a716-446655440000")
            @PathVariable String id
    ) {
        return ResponseEntity.ok(flightService.getFlightById(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('pilot', 'admin', 'hub_operator')")
    @Operation(summary = "Update flight plan", description = "Modify an existing flight plan before it becomes active")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Flight plan updated successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightVm.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Invalid flight state or request payload", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public ResponseEntity<FlightVm> updateFlight(
            @Parameter(description = "Unique UUID identifier of the flight", example = "550e8400-e29b-41d4-a716-446655440000")
            @PathVariable String id,
            @Valid @RequestBody FlightPutVm flightPutVm
    ) {
        return ResponseEntity.ok(flightService.updateFlight(id, flightPutVm));
    }

    @PostMapping("/{id}/authorize")
    @PreAuthorize("hasAnyRole('admin', 'atc')")
    @Operation(summary = "Authorize flight plan", description = "ATC authorizes flight to proceed")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Flight authorized successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightVm.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Flight is not in planned/scheduled state", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public ResponseEntity<FlightVm> authorizeFlight(
            @Parameter(description = "Unique UUID identifier of the flight", example = "550e8400-e29b-41d4-a716-446655440000")
            @PathVariable String id
    ) {
        return ResponseEntity.ok(flightService.authorizeFlight(id));
    }

    @PostMapping("/{id}/reject")
    @PreAuthorize("hasAnyRole('admin', 'atc')")
    @Operation(summary = "Reject flight authorization", description = "ATC rejects flight authorization with a reason")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Flight rejected successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightVm.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Invalid flight state", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public ResponseEntity<FlightVm> rejectFlight(
            @Parameter(description = "Unique UUID identifier of the flight", example = "550e8400-e29b-41d4-a716-446655440000")
            @PathVariable String id,
            @RequestBody(required = false) FlightRejectVm rejectVm
    ) {
        return ResponseEntity.ok(flightService.rejectFlight(id, rejectVm));
    }

    @PostMapping("/{id}/start")
    @PreAuthorize("hasAnyRole('pilot', 'admin', 'hub_operator')")
    @Operation(summary = "Start flight", description = "Takeoff drone and mark flight as active")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Flight started successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightVm.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Flight is not authorized", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public ResponseEntity<FlightVm> startFlight(
            @Parameter(description = "Unique UUID identifier of the flight", example = "550e8400-e29b-41d4-a716-446655440000")
            @PathVariable String id
    ) {
        return ResponseEntity.ok(flightService.startFlight(id));
    }

    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAnyRole('pilot', 'admin', 'hub_operator')")
    @Operation(summary = "Complete flight", description = "Land drone safely and mark flight as completed")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Flight completed successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightVm.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Flight is not in active state", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public ResponseEntity<FlightVm> completeFlight(
            @Parameter(description = "Unique UUID identifier of the flight", example = "550e8400-e29b-41d4-a716-446655440000")
            @PathVariable String id,
            @Parameter(description = "Optional actual landing Hub ID (e.g. departure hub after RTH)")
            @RequestParam(required = false) String landingHubId
    ) {
        return ResponseEntity.ok(flightService.completeFlight(id, landingHubId));
    }

    @PostMapping("/{id}/abort")
    @PreAuthorize("hasAnyRole('admin', 'hub_operator', 'pilot', 'atc')")
    @Operation(summary = "Abort flight", description = "Emergency abort or cancel flight")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Flight aborted successfully",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightVm.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Flight cannot be aborted", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public ResponseEntity<FlightVm> abortFlight(
            @Parameter(description = "Unique UUID identifier of the flight", example = "550e8400-e29b-41d4-a716-446655440000")
            @PathVariable String id,
            @RequestBody(required = false) FlightAbortVm abortVm
    ) {
        return ResponseEntity.ok(flightService.abortFlight(id, abortVm));
    }

    @PostMapping("/{id}/return-to-home")
    @PreAuthorize("hasAnyRole('admin', 'hub_operator', 'pilot', 'atc')")
    @Operation(
            summary = "Execute standards-compliant Return-to-Home (RTH)",
            description = "Computes and validates a SORA-contained backtrack RTH corridor against live dynamic airspace, physics battery reserves, and 4D traffic separation (with automatic safe fallback to an alternate vertiport or immediate landing), persists contingencyRoute, and dispatches C2 waypoints to the aircraft."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Contingency maneuver validated, persisted, and dispatched",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightContingencyActionVm.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Flight is not active/diverted or RTH blocked with safe fallback disabled", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public ResponseEntity<FlightContingencyActionVm> returnToHome(
            @Parameter(description = "Unique UUID identifier of the flight")
            @PathVariable String id,
            @RequestBody(required = false) FlightRthPostVm rthPostVm
    ) {
        return ResponseEntity.ok(flightService.executeReturnToHome(id, rthPostVm));
    }

    @PostMapping("/{id}/divert")
    @PreAuthorize("hasAnyRole('admin', 'hub_operator', 'pilot', 'atc')")
    @Operation(
            summary = "Divert active flight to an alternate vertiport hub",
            description = "Validates the 2-phase TOD approach corridor to the target hub against live dynamic airspace, physics battery reserves, and 4D traffic separation, persists contingencyRoute, and dispatches C2 waypoints to the aircraft."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Diversion corridor validated, persisted, and dispatched",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = FlightContingencyActionVm.class)
                    )
            ),
            @ApiResponse(responseCode = "400", description = "Flight not active/diverted, airspace violation, or insufficient battery", content = @Content),
            @ApiResponse(responseCode = "404", description = "Flight or target hub not found", content = @Content)
    })
    public ResponseEntity<FlightContingencyActionVm> divertFlight(
            @Parameter(description = "Unique UUID identifier of the flight")
            @PathVariable String id,
            @Valid @RequestBody FlightDivertPostVm divertPostVm
    ) {
        return ResponseEntity.ok(flightService.executeDivert(id, divertPostVm));
    }

    @PostMapping("/{id}/sora/assess")
    @PreAuthorize("hasAnyRole('admin', 'hub_operator', 'pilot', 'atc')")
    @Operation(summary = "Recompute SORA v2.5 assessment", description = "Computes and stores JARUS SORA v2.5 GRC, ARC, SAIL, and Vietnam regulatory tiers")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "SORA assessment computed and saved",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = SoraAssessmentVm.class)
                    )
            ),
            @ApiResponse(responseCode = "404", description = "Flight not found", content = @Content)
    })
    public ResponseEntity<SoraAssessmentVm> assessFlightSora(
            @Parameter(description = "Unique UUID identifier of the flight")
            @PathVariable String id
    ) {
        return ResponseEntity.ok(flightService.assessFlightSora(id));
    }
}

