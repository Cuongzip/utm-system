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
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

@Schema(description = "Request payload for registering a new Flight Plan")
public record FlightPostVm(
        @Size(min = 3, max = 50, message = "Flight number must be between 3 and 50 characters")
        @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "Flight number must contain only alphanumeric characters, dashes, and underscores")
        String flightNumber,
        @NotBlank(message = "Drone ID cannot be blank") String droneId,
        @NotBlank(message = "Departure Hub ID cannot be blank") String departureHubId,
        @NotBlank(message = "Arrival Hub ID cannot be blank") String arrivalHubId,
        String pilotId,
        @NotNull(message = "Scheduled departure time is required") ZonedDateTime scheduledDeparture,
        @NotNull(message = "Scheduled arrival time is required") ZonedDateTime scheduledArrival,
        Double cruisingAltitudeM,
        String notes,
        String executionId,
        GeoJsonLineStringVm plannedRoute,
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
        RiskAssessmentLevel riskAssessment,
        String missionType,
        Map<String, Object> missionData,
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
    public FlightPostVm(
            String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, String executionId,
            GeoJsonLineStringVm plannedRoute,
            List<FlightWaypointVm> waypoints, String missionId, Integer legIndex,
            Integer totalLegs, String dependsOnFlightId, Double payloadWeightKg,
            FlightType flightType, FlightOperationMode operationMode, Double minAltitudeM,
            Double maxAltitudeM, RiskAssessmentLevel riskAssessment, String missionType,
            Map<String, Object> missionData, Double expectedInitialBatteryPct,
            Integer minimumTurnaroundMinutes, String arrivalStopoverType,
            Double corridorRadiusM, Double altitudeBufferM) {
        this(flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, cruisingAltitudeM, notes, executionId, plannedRoute,
                waypoints, missionId, legIndex, totalLegs, dependsOnFlightId, payloadWeightKg,
                flightType, operationMode, minAltitudeM, maxAltitudeM, riskAssessment, missionType,
                missionData, expectedInitialBatteryPct, minimumTurnaroundMinutes, arrivalStopoverType,
                corridorRadiusM, altitudeBufferM,
                null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    }
    public FlightPostVm(
            String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, String executionId,
            GeoJsonLineStringVm plannedRoute) {
        this(flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, cruisingAltitudeM, notes, executionId, plannedRoute,
                null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, 0, "none", null, null);
    }

    public FlightPostVm(
            String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, String executionId,
            GeoJsonLineStringVm plannedRoute,
            List<FlightWaypointVm> waypoints) {
        this(flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, cruisingAltitudeM, notes, executionId, plannedRoute,
                waypoints, null, null, null, null, null, null, null, null, null, null, null,
                null, null, 0, "none", null, null);
    }

    public FlightPostVm(
            String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, String executionId,
            GeoJsonLineStringVm plannedRoute,
            List<FlightWaypointVm> waypoints, String missionId, Integer legIndex,
            Integer totalLegs, String dependsOnFlightId, Double payloadWeightKg) {
        this(flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, cruisingAltitudeM, notes, executionId, plannedRoute,
                waypoints, missionId, legIndex, totalLegs, dependsOnFlightId, payloadWeightKg,
                null, null, null, null, null, null, null, null, 0, "none", null, null);
    }

    public FlightPostVm(
            String flightNumber, String droneId, String departureHubId, String arrivalHubId,
            String pilotId, ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival,
            Double cruisingAltitudeM, String notes, String executionId,
            GeoJsonLineStringVm plannedRoute,
            List<FlightWaypointVm> waypoints, String missionId, Integer legIndex,
            Integer totalLegs, String dependsOnFlightId, Double payloadWeightKg,
            FlightType flightType, FlightOperationMode operationMode, Double minAltitudeM,
            Double maxAltitudeM, RiskAssessmentLevel riskAssessment, String missionType,
            Map<String, Object> missionData, Double expectedInitialBatteryPct,
            Integer minimumTurnaroundMinutes, String arrivalStopoverType) {
        this(flightNumber, droneId, departureHubId, arrivalHubId, pilotId, scheduledDeparture,
                scheduledArrival, cruisingAltitudeM, notes, executionId, plannedRoute,
                waypoints, missionId, legIndex, totalLegs, dependsOnFlightId, payloadWeightKg,
                flightType, operationMode, minAltitudeM, maxAltitudeM, riskAssessment, missionType,
                missionData, expectedInitialBatteryPct, minimumTurnaroundMinutes, arrivalStopoverType,
                null, null);
    }
}
