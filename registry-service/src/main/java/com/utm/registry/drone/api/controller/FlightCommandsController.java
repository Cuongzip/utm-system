package com.utm.registry.drone.api.controller;

import com.utm.registry.drone.api.viewmodel.command.DroneCommandVm;
import com.utm.registry.drone.application.DroneCommandService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/commands")
@RequiredArgsConstructor
@Tag(name = "Flight Command History", description = "Lookup tactical commands dispatched during a specific flight")
public class FlightCommandsController {

    private final DroneCommandService droneCommandService;

    @GetMapping("/flight/{flightId}")
    @PreAuthorize("hasAnyRole('admin', 'atc', 'hub_operator', 'pilot')")
    @Operation(summary = "Get all commands associated with a Flight ID")
    public ResponseEntity<List<DroneCommandVm>> getCommandsByFlightId(@PathVariable String flightId) {
        return ResponseEntity.ok(droneCommandService.getCommandsByFlightId(flightId));
    }
}
