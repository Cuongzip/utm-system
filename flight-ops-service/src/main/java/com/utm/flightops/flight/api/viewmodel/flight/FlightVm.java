package com.utm.flightops.flight.api.viewmodel.flight;

import com.utm.flightops.flight.domain.model.AirRiskClass;
import com.utm.flightops.flight.domain.model.AirspaceEncounterCategory;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightOperationMode;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.IdentificationTechnology;
import com.utm.flightops.flight.domain.model.LostC2LinkProcedure;
import com.utm.flightops.flight.domain.model.OperationCategory;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.RiskAssessmentLevel;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.domain.model.Verdict;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

@Schema(description = "Detailed profile and telemetry status of a Flight Plan / Operation")
public record FlightVm(
        String id,
        String flightNumber,
        String droneId,
        String departureHubId,
        String arrivalHubId,
        String pilotId,
        ZonedDateTime scheduledDeparture,
        ZonedDateTime scheduledArrival,
        ZonedDateTime actualDeparture,
        ZonedDateTime actualArrival,
        Double cruisingAltitudeM,
        String executionId,
        GeoJsonLineStringVm plannedRoute,
        GeoJsonLineStringVm actualRoute,
        FlightAuthorizationStatus authorizationStatus,
        ConformanceStatus conformanceStatus,
        FlightStatus status,
        Verdict feasibilityVerdict,
        String feasibilityOverride,
        String notes,
        ZonedDateTime createdOn,
        String createdBy,
        ZonedDateTime lastModifiedOn,
        String lastModifiedBy,
        List<FlightWaypointVm> waypoints,
        String missionId,
        Integer legIndex,
        Integer totalLegs,
        String dependsOnFlightId,
        Double payloadWeightKg,
        FlightType flightType,
        FlightOperationMode operationMode,
        Double minAltitudeM,
        Double maxAltitudeM,
        String authorizationNumber,
        String authorizedBy,
        ZonedDateTime authorizedAt,
        RiskAssessmentLevel riskAssessment,
        String missionType,
        Map<String, Object> missionData,
        Map<String, Object> weatherConditions,
        Double expectedInitialBatteryPct,
        Integer minimumTurnaroundMinutes,
        String arrivalStopoverType,
        Double corridorRadiusM,
        Double altitudeBufferM,
        OperationCategory operationCategory,
        VisualLineOfSightMode vlosMode,
        LostC2LinkProcedure lostC2LinkProcedure,
        IdentificationTechnology identificationTechnology,
        List<String> expectedConnectivityMethods,
        Integer enduranceMinutes,
        String operatorRegistrationNumber,
        String aircraftSerialNumber,
        Integer priority,
        Boolean specialOperation,
        OperationalIntentState operationalIntentState,
        String authorizationUuid,
        ZonedDateTime activationConfirmedAt,
        String activationConfirmedBy,
        ZonedDateTime activationDeadline,
        PopulationDensityClass populationDensityClass,
        Integer groundMitigationScore,
        AirspaceEncounterCategory airspaceEncounterCategory,
        Integer arcStrategicMitigation,
        Integer initialGrc,
        Integer finalGrc,
        AirRiskClass initialArc,
        AirRiskClass residualArc,
        SailLevel sailLevel,
        Double adjacentAreaRadiusKm,
        Double groundRiskBufferM,
        SoraAssessmentVm soraAssessmentJson,
        GeoJsonLineStringVm contingencyRoute
) {
    public FlightVm(
            String id, String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            ZonedDateTime actualDeparture, ZonedDateTime actualArrival, Double cruisingAltitudeM,
            String executionId, GeoJsonLineStringVm plannedRoute, GeoJsonLineStringVm actualRoute,
            FlightAuthorizationStatus authorizationStatus, ConformanceStatus conformanceStatus,
            FlightStatus status, Verdict feasibilityVerdict, String feasibilityOverride,
            String notes, ZonedDateTime createdOn, String createdBy, ZonedDateTime lastModifiedOn,
            String lastModifiedBy, List<FlightWaypointVm> waypoints, String missionId,
            Integer legIndex, Integer totalLegs, String dependsOnFlightId, Double payloadWeightKg,
            FlightType flightType, FlightOperationMode operationMode, Double minAltitudeM,
            Double maxAltitudeM, String authorizationNumber, String authorizedBy,
            ZonedDateTime authorizedAt, RiskAssessmentLevel riskAssessment, String missionType,
            Map<String, Object> missionData, Map<String, Object> weatherConditions,
            Double expectedInitialBatteryPct, Integer minimumTurnaroundMinutes,
            String arrivalStopoverType, Double corridorRadiusM, Double altitudeBufferM) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, actualDeparture, actualArrival, cruisingAltitudeM, executionId,
                plannedRoute, actualRoute, authorizationStatus, conformanceStatus, status,
                feasibilityVerdict, feasibilityOverride, notes, createdOn, createdBy,
                lastModifiedOn, lastModifiedBy, waypoints, missionId, legIndex, totalLegs,
                dependsOnFlightId, payloadWeightKg, flightType, operationMode, minAltitudeM,
                maxAltitudeM, authorizationNumber, authorizedBy, authorizedAt, riskAssessment,
                missionType, missionData, weatherConditions, expectedInitialBatteryPct,
                minimumTurnaroundMinutes, arrivalStopoverType, corridorRadiusM, altitudeBufferM,
                OperationCategory.SPECIFIC, VisualLineOfSightMode.BVLOS, LostC2LinkProcedure.RETURN_TO_HOME,
                IdentificationTechnology.NETWORK_REMOTE_ID, null, null, null, null, 0, Boolean.FALSE,
                OperationalIntentState.PLANNED, null, null, null, null,
                PopulationDensityClass.SUBURBAN_UNDER_500, 0, null, 0, null, null, null, null,
                null, null, null, null, null);
    }
    public FlightVm(
            String id, String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            ZonedDateTime actualDeparture, ZonedDateTime actualArrival, Double cruisingAltitudeM,
            String executionId, GeoJsonLineStringVm plannedRoute, GeoJsonLineStringVm actualRoute,
            FlightAuthorizationStatus authorizationStatus, ConformanceStatus conformanceStatus,
            FlightStatus status, Verdict feasibilityVerdict, String feasibilityOverride,
            String notes, ZonedDateTime createdOn, String createdBy, ZonedDateTime lastModifiedOn,
            String lastModifiedBy) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, actualDeparture, actualArrival, cruisingAltitudeM, executionId,
                plannedRoute, actualRoute, authorizationStatus, conformanceStatus, status,
                feasibilityVerdict, feasibilityOverride, notes, createdOn, createdBy,
                lastModifiedOn, lastModifiedBy, null, null, null, null, null, 0.0,
                FlightType.DELIVERY, FlightOperationMode.AUTONOMOUS, null, null, null, null, null, null, null, null, null,
                null, 0, "none", 15.0, 10.0);
    }

    public FlightVm(
            String id, String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            ZonedDateTime actualDeparture, ZonedDateTime actualArrival, Double cruisingAltitudeM,
            String executionId, GeoJsonLineStringVm plannedRoute, GeoJsonLineStringVm actualRoute,
            FlightAuthorizationStatus authorizationStatus, ConformanceStatus conformanceStatus,
            FlightStatus status, Verdict feasibilityVerdict, String feasibilityOverride,
            String notes, ZonedDateTime createdOn, String createdBy, ZonedDateTime lastModifiedOn,
            String lastModifiedBy, List<FlightWaypointVm> waypoints) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, actualDeparture, actualArrival, cruisingAltitudeM, executionId,
                plannedRoute, actualRoute, authorizationStatus, conformanceStatus, status,
                feasibilityVerdict, feasibilityOverride, notes, createdOn, createdBy,
                lastModifiedOn, lastModifiedBy, waypoints, null, null, null, null, 0.0,
                FlightType.DELIVERY, FlightOperationMode.AUTONOMOUS, null, null, null, null, null, null, null, null, null,
                null, 0, "none", 15.0, 10.0);
    }

    public FlightVm(
            String id, String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            ZonedDateTime actualDeparture, ZonedDateTime actualArrival, Double cruisingAltitudeM,
            String executionId, GeoJsonLineStringVm plannedRoute, GeoJsonLineStringVm actualRoute,
            FlightAuthorizationStatus authorizationStatus, ConformanceStatus conformanceStatus,
            FlightStatus status, Verdict feasibilityVerdict, String feasibilityOverride,
            String notes, ZonedDateTime createdOn, String createdBy, ZonedDateTime lastModifiedOn,
            String lastModifiedBy, List<FlightWaypointVm> waypoints, String missionId,
            Integer legIndex, Integer totalLegs, String dependsOnFlightId, Double payloadWeightKg) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, actualDeparture, actualArrival, cruisingAltitudeM, executionId,
                plannedRoute, actualRoute, authorizationStatus, conformanceStatus, status,
                feasibilityVerdict, feasibilityOverride, notes, createdOn, createdBy,
                lastModifiedOn, lastModifiedBy, waypoints, missionId, legIndex, totalLegs, dependsOnFlightId, payloadWeightKg,
                FlightType.DELIVERY, FlightOperationMode.AUTONOMOUS, null, null, null, null, null, null, null, null, null,
                null, 0, "none", 15.0, 10.0);
    }

    public FlightVm(
            String id, String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            ZonedDateTime actualDeparture, ZonedDateTime actualArrival, Double cruisingAltitudeM,
            String executionId, GeoJsonLineStringVm plannedRoute, GeoJsonLineStringVm actualRoute,
            FlightAuthorizationStatus authorizationStatus, ConformanceStatus conformanceStatus,
            FlightStatus status, Verdict feasibilityVerdict, String feasibilityOverride,
            String notes, ZonedDateTime createdOn, String createdBy, ZonedDateTime lastModifiedOn,
            String lastModifiedBy, List<FlightWaypointVm> waypoints, String missionId,
            Integer legIndex, Integer totalLegs, String dependsOnFlightId, Double payloadWeightKg,
            FlightType flightType, FlightOperationMode operationMode, Double minAltitudeM,
            Double maxAltitudeM, String authorizationNumber, String authorizedBy,
            ZonedDateTime authorizedAt, RiskAssessmentLevel riskAssessment, String missionType,
            Map<String, Object> missionData, Map<String, Object> weatherConditions,
            Double expectedInitialBatteryPct, Integer minimumTurnaroundMinutes,
            String arrivalStopoverType) {
        this(id, flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, actualDeparture, actualArrival, cruisingAltitudeM, executionId,
                plannedRoute, actualRoute, authorizationStatus, conformanceStatus, status,
                feasibilityVerdict, feasibilityOverride, notes, createdOn, createdBy,
                lastModifiedOn, lastModifiedBy, waypoints, missionId, legIndex, totalLegs,
                dependsOnFlightId, payloadWeightKg, flightType, operationMode, minAltitudeM,
                maxAltitudeM, authorizationNumber, authorizedBy, authorizedAt, riskAssessment,
                missionType, missionData, weatherConditions, expectedInitialBatteryPct,
                minimumTurnaroundMinutes, arrivalStopoverType, 15.0, 10.0);
    }
}
