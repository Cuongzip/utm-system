package com.utm.registry.hub.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.utm.registry.hub.domain.model.HubStatus;
import com.utm.registry.hub.domain.model.VertiportClass;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.Map;

@Schema(description = "Request payload for updating an existing Hub / Vertiport")
public record HubPutVm(
        @Size(min = 1, max = 255, message = "Hub name must be between 1 and 255 characters")
        String name,
        String organizationId,
        @Valid LocationVm location,
        @PositiveOrZero(message = "Altitude MSL must be >= 0") Double altitudeMsl,
        @Positive(message = "Airspace radius must be positive") Double airspaceRadius,
        HubStatus status,
        @Positive(message = "Max simultaneous drones must be positive") Integer maxSimultaneousDrones,
        @PositiveOrZero(message = "Airspace floor must be >= 0") Double airspaceFloor,
        @Positive(message = "Airspace ceiling must be positive") Double airspaceCeiling,
        String timezone,
        Map<String, Object> capabilities,
        Map<String, Object> contactInfo,
        VertiportClass vertiportClass,
        Double controllingDimensionDM,
        Double propulsionDimensionRdM,
        Double tlofDiameterM,
        Double fatoDiameterM,
        Double safetyAreaWidthM,
        Double dcaRadiusM,
        Double approachBearingDeg,
        Double departureBearingDeg,
        Double surfaceSlopePct,
        String turbulenceHazardNotes,
        Boolean emiHazardPresent,
        Boolean windConeInstalled) {

    public HubPutVm(
            String name,
            String organizationId,
            LocationVm location,
            Double altitudeMsl,
            Double airspaceRadius,
            HubStatus status,
            Integer maxSimultaneousDrones,
            Double airspaceFloor,
            Double airspaceCeiling,
            String timezone,
            Map<String, Object> capabilities,
            Map<String, Object> contactInfo) {
        this(name, organizationId, location, altitudeMsl, airspaceRadius, status,
                maxSimultaneousDrones, airspaceFloor, airspaceCeiling, timezone, capabilities, contactInfo,
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    public HubPutVm(
            String name,
            LocationVm location,
            Double altitudeMsl,
            Double airspaceRadius,
            HubStatus status) {
        this(name, null, location, altitudeMsl, airspaceRadius, status, null, null, null, null, null, null);
    }

    public HubPutVm(
            String name,
            LocationVm location,
            Double altitudeMsl,
            Double airspaceRadius,
            HubStatus status,
            Integer maxSimultaneousDrones,
            Double airspaceFloor,
            Double airspaceCeiling) {
        this(name, null, location, altitudeMsl, airspaceRadius, status, maxSimultaneousDrones, airspaceFloor, airspaceCeiling, null, null, null);
    }

    @JsonIgnore
    @Schema(hidden = true)
    @AssertTrue(message = "Airspace ceiling must be greater than airspace floor")
    public boolean isAirspaceBoundsValid() {
        if (airspaceFloor != null && airspaceCeiling != null) {
            return airspaceCeiling > airspaceFloor;
        }
        return true;
    }
}
