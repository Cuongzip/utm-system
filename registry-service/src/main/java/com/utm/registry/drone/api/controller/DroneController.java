package com.utm.registry.drone.api.controller;

import com.utm.registry.drone.api.viewmodel.drone.DroneBatchLookupVm;
import com.utm.registry.drone.api.viewmodel.drone.DroneListVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePostVm;
import com.utm.registry.drone.api.viewmodel.drone.DronePutVm;
import com.utm.registry.drone.api.viewmodel.drone.DroneVm;
import com.utm.registry.drone.application.DroneService;
import com.utm.registry.drone.domain.model.DroneStatus;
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

import java.util.Map;

@RestController
@RequestMapping("/api/v1/drones")
@RequiredArgsConstructor
@Tag(name = "Drones / UAS Management", description = "Management of Unmanned Aircraft Systems (Drones / UAS), payloads, battery, and readiness status")
public class DroneController {

    private final DroneService droneService;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List all Drones", description = "Retrieve a paginated and filtered list of registered drones in the DROPS-UTM system, including operational status and hardware connectivity.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Drones retrieved successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = DroneListVm.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
    })
    public ResponseEntity<DroneListVm> getDrones(
            @Parameter(description = "Filter by drone operational status") @RequestParam(required = false) DroneStatus status,
            @Parameter(description = "Filter by base / home hub station ID") @RequestParam(required = false) String homeHubId,
            @Parameter(description = "Filter by current parked hub station ID") @RequestParam(required = false) String currentHubId,
            @Parameter(description = "Alias for currentHubId") @RequestParam(required = false) String hubId,
            @Parameter(description = "Filter by owner organization ID") @RequestParam(required = false) String ownerId,
            @Parameter(description = "Search term for registration number, model, or manufacturer") @RequestParam(required = false) String search,
            @Parameter(description = "Page size limit (default: 20, 0 or negative for unpaged)") @RequestParam(defaultValue = "20") int limit,
            @Parameter(description = "Offset index (default: 0)") @RequestParam(defaultValue = "0") int offset) {
        String effectiveCurrentHub = (currentHubId != null && !currentHubId.isBlank()) ? currentHubId : hubId;
        return ResponseEntity.ok(droneService.getDrones(status, homeHubId, effectiveCurrentHub, ownerId, search, limit, offset));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('admin', 'hub_operator', 'pilot')")
    @Operation(summary = "Register new Drone", description = "Register a new Unmanned Aircraft System into the DROPS-UTM platform.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Drone registration details", required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = DronePostVm.class), examples = @ExampleObject(name = "DronePostSample", value = """
            {
              "registrationNumber": "VN-UAV-001",
              "manufacturer": "DJI",
              "model": "Matrice 350 RTK",
              "ownerId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
              "homeHubId": "96683f5a-769f-44aa-b4d3-16c72f2fe0a4",
              "batteryCapacityWh": 588.0,
              "maxPayload": 2.7
            }
            """)))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Drone registered successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = DroneVm.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request payload or validation error", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Owner organization or Hub station not found", content = @Content),
            @ApiResponse(responseCode = "409", description = "Registration number already exists", content = @Content)
    })
    public ResponseEntity<DroneVm> createDrone(@Valid @RequestBody DronePostVm dronePostVm) {
        DroneVm createdDrone = droneService.createDrone(dronePostVm);
        return ResponseEntity.status(HttpStatus.CREATED).body(createdDrone);
    }

    @PostMapping(value = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Batch lookup Drones by IDs", description = "Retrieve up to 200 base drone profiles (unenriched) by UUID in a single request, preserving requested order and omitting unknown IDs.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Drones retrieved successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = DroneListVm.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request payload or batch exceeds 200 IDs", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content)
    })
    public ResponseEntity<DroneListVm> getDronesByIds(@Valid @RequestBody DroneBatchLookupVm request) {
        return ResponseEntity.ok(droneService.getDronesByIds(request.ids()));
    }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get Drone by ID", description = "Retrieve complete technical profile, specifications, owner organization, base hub, and device connectivity of a drone.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Drone details retrieved successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = DroneVm.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "404", description = "Drone not found by ID", content = @Content)
    })
    public ResponseEntity<DroneVm> getDroneById(
            @Parameter(description = "Unique UUID identifier of the drone", example = "3fa85f64-5717-4562-b3fc-2c963f66afa6") @PathVariable String id,
            @Parameter(description = "Include cross-submodule organization, hub, and connectivity enrichment") @RequestParam(defaultValue = "true") boolean enrich) {
        return ResponseEntity.ok(droneService.getDroneById(id, enrich));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAnyRole('admin', 'hub_operator', 'pilot')")
    @Operation(summary = "Update Drone information", description = "Update operational status, assigned hub station, battery capacity, or max payload. In-flight drones cannot change hub or switch to maintenance.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(description = "Drone update payload", required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = DronePutVm.class), examples = @ExampleObject(name = "DronePutSample", value = """
            {
              "homeHubId": "96683f5a-769f-44aa-b4d3-16c72f2fe0a4",
              "batteryCapacityWh": 588.0,
              "maxPayload": 2.7,
              "status": "maintenance"
            }
            """)))
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Drone updated successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = DroneVm.class))),
            @ApiResponse(responseCode = "400", description = "Invalid request payload or drone currently in flight", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Drone or Hub not found", content = @Content)
    })
    public ResponseEntity<DroneVm> updateDrone(
            @Parameter(description = "Unique UUID identifier of the drone", example = "3fa85f64-5717-4562-b3fc-2c963f66afa6") @PathVariable String id,
            @Valid @RequestBody DronePutVm dronePutVm) {
        return ResponseEntity.ok(droneService.updateDrone(id, dronePutVm));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('admin')")
    @Operation(summary = "Deactivate / Remove Drone", description = "Safely deactivate an unmanned aircraft from operational service. In-flight drones cannot be removed.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Drone removed / deactivated successfully", content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, examples = @ExampleObject(value = "{\"message\": \"Drone deleted successfully\"}"))),
            @ApiResponse(responseCode = "400", description = "Drone currently in flight cannot be deleted", content = @Content),
            @ApiResponse(responseCode = "401", description = "Unauthorized - JWT authentication required", content = @Content),
            @ApiResponse(responseCode = "403", description = "Forbidden - Insufficient permissions", content = @Content),
            @ApiResponse(responseCode = "404", description = "Drone not found by ID", content = @Content)
    })
    public ResponseEntity<Map<String, String>> deleteDrone(
            @Parameter(description = "Unique UUID identifier of the drone", example = "3fa85f64-5717-4562-b3fc-2c963f66afa6") @PathVariable String id) {
        droneService.deleteDrone(id);
        return ResponseEntity.ok(Map.of("message", "Drone retired successfully"));
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('admin', 'hub_operator', 'pilot', 'atc')")
    @Operation(summary = "Update Drone operational status")
    public ResponseEntity<DroneVm> updateDroneStatus(
            @PathVariable String id,
            @RequestBody Map<String, String> payload) {
        DroneStatus newStatus = DroneStatus.fromValue(payload.get("status"));
        return ResponseEntity.ok(droneService.updateDroneStatus(id, newStatus));
    }

    @PutMapping("/{id}/hub")
    @PreAuthorize("hasAnyRole('admin', 'hub_operator')")
    @Operation(summary = "Transfer Drone to another Hub")
    public ResponseEntity<DroneVm> updateDroneHub(
            @PathVariable String id,
            @RequestBody Map<String, String> payload) {
        String targetHub = payload.getOrDefault("hubId", payload.get("currentHubId"));
        return ResponseEntity.ok(droneService.updateDroneHub(id, payload.get("homeHubId"), targetHub));
    }
}
