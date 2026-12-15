package com.utm.flightops.flight.api.viewmodel.flight;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.flightops.flight.domain.model.AirRiskClass;
import com.utm.flightops.flight.domain.model.AirspaceEncounterCategory;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.RiskAssessmentLevel;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "JARUS SORA v2.5 operational risk assessment and Vietnam statutory tier snapshot")
public record SoraAssessmentVm(
        PopulationDensityClass populationDensityClass,
        Integer groundMitigationScore,
        AirspaceEncounterCategory airspaceEncounterCategory,
        Integer arcStrategicMitigationRequested,
        Integer arcStrategicMitigationApplied,
        Double uaWeightKg,
        Double characteristicDimensionM,
        Double maxSpeedMs,
        Double cruisingAltitudeM,
        VisualLineOfSightMode vlosMode,
        Integer initialGrc,
        Integer finalGrc,
        Integer controlledGroundAreaFloor,
        AirRiskClass initialArc,
        AirRiskClass residualArc,
        SailLevel sailLevel,
        RiskAssessmentLevel summaryRiskLevel,
        Boolean certifiedCategoryRequired,
        Double adjacentAreaRadiusKm,
        Double groundRiskBufferM,
        String tmprLevel,
        Double tmprMaxRiskRatio,
        Map<String, String> keyOsoLevels,
        String vietnamMtowClass,
        String requiredPilotLicense,
        String permitAuthority,
        String supervisionAuthority,
        Boolean permitExempt,
        List<String> notes,
        ZonedDateTime assessedAt
) {
}
