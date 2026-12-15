package com.utm.registry.hub.domain.model;

public record HubGeometrySpec(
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
        Boolean emiHazardPresent,
        Boolean windConeInstalled
) {
}
