package com.utm.registry.hub.api.controller;

import com.utm.registry.hub.api.viewmodel.HubBatchLookupVm;
import com.utm.registry.hub.api.viewmodel.HubListVm;
import com.utm.registry.hub.api.viewmodel.HubOperationalStatusVm;
import com.utm.registry.hub.api.viewmodel.HubPostVm;
import com.utm.registry.hub.api.viewmodel.HubPutVm;
import com.utm.registry.hub.api.viewmodel.HubVm;
import com.utm.registry.hub.application.HubService;
import com.utm.registry.hub.domain.model.HubStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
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

@RestController
@RequestMapping("/api/v1/hubs")
@RequiredArgsConstructor
@Tag(name = "Hubs Management", description = "Takeoff/Landing Vertiport and Hub Station Management")
public class HubController {

    private final HubService hubService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List Hubs", description = "Retrieve a paginated and filtered list of registered Takeoff/Landing Hubs / Vertiports.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Hubs retrieved successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = HubListVm.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
    })
    public ResponseEntity<HubListVm> getHubs(
            @Parameter(description = "Search term for hub name or callsign code") @RequestParam(required = false) String search,
            @Parameter(description = "Filter by operational status (active, inactive, maintenance)") @RequestParam(required = false) HubStatus status,
            @Parameter(description = "Page size limit (default: 20, 0 or negative for unpaged)") @RequestParam(defaultValue = "20") int limit,
            @Parameter(description = "Offset index (default: 0)") @RequestParam(defaultValue = "0") int offset) {
        return ResponseEntity.ok(hubService.getHubs(search, status, limit, offset));
    }

    @PostMapping(value = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Batch lookup Hubs by IDs", description = "Retrieve up to 200 hubs by UUID in a single request, preserving requested order and omitting unknown IDs.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Hubs retrieved successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = HubListVm.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request payload or batch exceeds 200 IDs", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
    })
    public ResponseEntity<HubListVm> getHubsByIds(@Valid @RequestBody HubBatchLookupVm request) {
        return ResponseEntity.ok(hubService.getHubsByIds(request.ids()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get Hub by ID", description = "Retrieve operational specifications and coordinates of a Hub.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Hub details retrieved successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = HubVm.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "404", description = "Hub not found with the specified ID", content = @Content)
    })
    public ResponseEntity<HubVm> getHubById(
            @Parameter(description = "Unique UUID of the Hub", example = "96683f5a-769f-44aa-b4d3-16c72f2fe0a4") @PathVariable String id) {
        return ResponseEntity.ok(hubService.getHubById(id));
    }

    @GetMapping("/{id}/status")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get real-time Hub operational status and capacity utilization")
    public ResponseEntity<HubOperationalStatusVm> getHubOperationalStatus(@PathVariable String id) {
        return ResponseEntity.ok(hubService.getHubOperationalStatus(id));
    }

    @PostMapping
    @PreAuthorize("hasRole('admin')")
    @Operation(summary = "Create a new Hub", description = "Register a new Takeoff/Landing Hub or Vertiport. Requires admin role.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Hub registration parameters", required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = HubPostVm.class), examples = @ExampleObject(name = "HubSample", value = """
            {
              "code": "HUB-SGN-01",
              "name": "Central Vertiport Hub D1",
              "location": { "latitude": 10.7769, "longitude": 106.7009 },
              "altitudeMsl": 12.5,
              "airspaceRadius": 1500.0
            }
            """)))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Hub created successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = HubVm.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request payload or validation error", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Admin role required", content = @Content),
            @ApiResponse(responseCode = "409", description = "Hub code already exists", content = @Content)
    })
    public ResponseEntity<HubVm> createHub(@Valid @RequestBody HubPostVm hubPostVm) {
        HubVm createdHub = hubService.createHub(hubPostVm);
        return ResponseEntity.status(HttpStatus.CREATED).body(createdHub);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('admin', 'hub_operator')")
    @Operation(summary = "Update Hub information", description = "Update operational specifications or maintenance status of an existing Hub. Requires admin or hub_operator role.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Hub update parameters", required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = HubPutVm.class), examples = @ExampleObject(name = "MaintenanceUpdate", value = """
            {
              "name": "Central Vertiport Hub D1 (Expansion)",
              "altitudeMsl": 15.0,
              "airspaceRadius": 2000.0,
              "status": "maintenance"
            }
            """)))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Hub updated successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = HubVm.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request parameters", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Hub not found", content = @Content)
    })
    public ResponseEntity<HubVm> updateHub(
            @Parameter(description = "Unique UUID of the Hub", example = "96683f5a-769f-44aa-b4d3-16c72f2fe0a4") @PathVariable String id,
            @Valid @RequestBody HubPutVm hubPutVm) {
        return ResponseEntity.ok(hubService.updateHub(id, hubPutVm));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('admin')")
    @Operation(summary = "Deactivate Hub", description = "Deactivate a Hub by switching its status to inactive. Requires admin role.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Hub deactivated successfully"),
            @ApiResponse(responseCode = "400", description = "Cannot deactivate hub with flights currently active", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Admin role required", content = @Content),
            @ApiResponse(responseCode = "404", description = "Hub not found", content = @Content)
    })
    public ResponseEntity<Void> deleteHub(
            @Parameter(description = "Unique UUID of the Hub", example = "96683f5a-769f-44aa-b4d3-16c72f2fe0a4") @PathVariable String id) {
        hubService.deactivateHub(id);
        return ResponseEntity.noContent().build();
    }
}
