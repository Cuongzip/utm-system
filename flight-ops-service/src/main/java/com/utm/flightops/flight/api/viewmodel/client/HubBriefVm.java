package com.utm.flightops.flight.api.viewmodel.client;

import com.utm.flightops.flight.api.viewmodel.flight.LocationVm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Brief summary and coordinates of Takeoff/Landing Hub retrieved from Hub Service")
public record HubBriefVm(
        @Schema(description = "Unique UUID identifier of the Hub", example = "96683f5a-769f-44aa-b4d3-16c72f2fe0a4")
        String id,

        @Schema(description = "Unique identification code / callsign of the Hub", example = "HUB-SGN-D1")
        String code,

        @Schema(description = "Display name of the Hub / Vertiport", example = "Central Vertiport Hub D1")
        String name,

        @Schema(description = "GPS Location coordinates")
        LocationVm location,

        @Schema(description = "Altitude MSL in meters (m)", example = "12.5")
        Double altitudeMsl,

        @Schema(description = "Maximum simultaneous active drones allowed at hub", example = "10")
        Integer maxSimultaneousDrones,

        @Schema(description = "Operational status of the hub", example = "active")
        String status,

        @Schema(description = "Whether an electromagnetic interference hazard is flagged at the vertiport")
        Boolean emiHazardPresent,

        @Schema(description = "Whether the vertiport satisfies FAA/EASA geometry minimums")
        Boolean geometryCompliant
) {
    public HubBriefVm(
            String id,
            String code,
            String name,
            LocationVm location,
            Double altitudeMsl
    ) {
        this(id, code, name, location, altitudeMsl, null, null, null, null);
    }

    public HubBriefVm(
            String id,
            String code,
            String name,
            LocationVm location,
            Double altitudeMsl,
            Integer maxSimultaneousDrones
    ) {
        this(id, code, name, location, altitudeMsl, maxSimultaneousDrones, null, null, null);
    }
}


