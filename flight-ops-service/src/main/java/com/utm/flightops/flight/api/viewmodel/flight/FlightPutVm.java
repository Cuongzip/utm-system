package com.utm.flightops.flight.api.viewmodel.flight;

import com.utm.flightops.flight.domain.model.AirspaceEncounterCategory;
import com.utm.flightops.flight.domain.model.FlightOperationMode;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.IdentificationTechnology;
import com.utm.flightops.flight.domain.model.LostC2LinkProcedure;
import com.utm.flightops.flight.domain.model.OperationCategory;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.RiskAssessmentLevel;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

@Schema(description = "Request payload for updating an existing Flight Plan before departure")
public record FlightPutVm(
        String droneId,
        String departureHubId,
        String arrivalHubId,
        String pilotId,
        ZonedDateTime scheduledDeparture,
        ZonedDateTime scheduledArrival,
        Double cruisingAltitudeM,
        String notes,
        GeoJsonLineStringVm plannedRoute,
        GeoJsonLineStringVm actualRoute,
        List<FlightWaypointVm> waypoints,
        Double payloadWeightKg,
        FlightType flightType,
        FlightOperationMode operationMode,
        Double minAltitudeM,
        Double maxAltitudeM,
        RiskAssessmentLevel riskAssessment,
        String missionType,
        Map<String, Object> missionData,
        String dependsOnFlightId,
        Double expectedInitialBatteryPct,
        Integer minimumTurnaroundMinutes,
        String arrivalStopoverType,
        @DecimalMin(value = "1.0", message = "Corridor radius must be >= 1.0 m")
        @DecimalMax(value = "500.0", message = "Corridor radius must be <= 500.0 m")
        Double corridorRadiusM,
        @DecimalMin(value = "1.0", message = "Altitude buffer must be >= 1.0 m")
        @DecimalMax(value = "150.0", message = "Altitude buffer must be <= 150.0 m")
        Double altitudeBufferM,
        OperationCategory operationCategory,
        VisualLineOfSightMode vlosMode,
        LostC2LinkProcedure lostC2LinkProcedure,
        IdentificationTechnology identificationTechnology,
        List<String> expectedConnectivityMethods,
        @Min(value = 1, message = "Endurance must be at least 1 minute")
        Integer enduranceMinutes,
        @Size(max = 100, message = "Operator registration number must be <= 100 characters")
        String operatorRegistrationNumber,
        @Size(max = 100, message = "Aircraft serial number must be <= 100 characters")
        String aircraftSerialNumber,
        @Min(value = 0, message = "Priority must be >= 0")
        @Max(value = 100, message = "Priority must be <= 100")
        Integer priority,
        Boolean specialOperation,
        PopulationDensityClass populationDensityClass,
        @Min(value = 0, message = "Ground mitigation score must be >= 0")
        @Max(value = 4, message = "Ground mitigation score must be <= 4")
        Integer groundMitigationScore,
        AirspaceEncounterCategory airspaceEncounterCategory,
        @Min(value = 0, message = "ARC strategic mitigation must be >= 0")
        @Max(value = 1, message = "ARC strategic mitigation must be <= 1")
        Integer arcStrategicMitigation
) {
    public FlightPutVm(
            String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, GeoJsonLineStringVm plannedRoute,
            GeoJsonLineStringVm actualRoute,
            List<FlightWaypointVm> waypoints, Double payloadWeightKg, FlightType flightType,
            FlightOperationMode operationMode, Double minAltitudeM, Double maxAltitudeM,
            RiskAssessmentLevel riskAssessment, String missionType, Map<String, Object> missionData,
            String dependsOnFlightId, Double expectedInitialBatteryPct,
            Integer minimumTurnaroundMinutes, String arrivalStopoverType,
            Double corridorRadiusM, Double altitudeBufferM) {
        this(droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture, scheduledArrival,
                cruisingAltitudeM, notes, plannedRoute, actualRoute,
                waypoints, payloadWeightKg, flightType, operationMode,
                minAltitudeM, maxAltitudeM, riskAssessment, missionType, missionData,
                dependsOnFlightId, expectedInitialBatteryPct, minimumTurnaroundMinutes,
                arrivalStopoverType, corridorRadiusM, altitudeBufferM,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }
    public FlightPutVm(
            String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, GeoJsonLineStringVm plannedRoute,
            GeoJsonLineStringVm actualRoute) {
        this(droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture, scheduledArrival,
                cruisingAltitudeM, notes, plannedRoute, actualRoute,
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null);
    }

    public FlightPutVm(
            String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, GeoJsonLineStringVm plannedRoute,
            GeoJsonLineStringVm actualRoute,
            List<FlightWaypointVm> waypoints) {
        this(droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture, scheduledArrival,
                cruisingAltitudeM, notes, plannedRoute, actualRoute,
                waypoints, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null);
    }

    public FlightPutVm(
            String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, GeoJsonLineStringVm plannedRoute,
            GeoJsonLineStringVm actualRoute,
            List<FlightWaypointVm> waypoints, Double payloadWeightKg) {
        this(droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture, scheduledArrival,
                cruisingAltitudeM, notes, plannedRoute, actualRoute,
                waypoints, payloadWeightKg, null, null, null, null, null, null, null, null,
                null, null, null, null, null);
    }

    public FlightPutVm(
            String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, GeoJsonLineStringVm plannedRoute,
            GeoJsonLineStringVm actualRoute,
            List<FlightWaypointVm> waypoints, Double payloadWeightKg, FlightType flightType,
            FlightOperationMode operationMode, Double minAltitudeM, Double maxAltitudeM,
            RiskAssessmentLevel riskAssessment, String missionType, Map<String, Object> missionData,
            String dependsOnFlightId, Double expectedInitialBatteryPct,
            Integer minimumTurnaroundMinutes, String arrivalStopoverType) {
        this(droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture, scheduledArrival,
                cruisingAltitudeM, notes, plannedRoute, actualRoute,
                waypoints, payloadWeightKg, flightType, operationMode,
                minAltitudeM, maxAltitudeM, riskAssessment, missionType, missionData,
                dependsOnFlightId, expectedInitialBatteryPct, minimumTurnaroundMinutes,
                arrivalStopoverType, null, null);
    }
}
