package com.utm.flightops.flight.domain.model;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

public final class FlightDomainModels {

    private FlightDomainModels() {
    }

    public record HubAnchorPoint(double lat, double lon) {
    }

    public record WaypointCoord(double lat, double lon, Double alt) {
    }

    public record HubPadInterval(Instant start, Instant end) {
    }

    public record PlannedCorridor(List<List<Double>> coordinates, boolean backtracked) {
    }

    public record ContingencyEnergyCheck(
            boolean feasible,
            Double marginPct,
            Double requiredPct,
            Double liveBatteryPct) {
    }

    public record DroneEnergyProfile(
            Double batteryCapacityWh,
            Double hoverPowerW,
            Double cruisePowerW,
            Double cruiseSpeedMs,
            Double batteryHealthPct,
            Double windToleranceMs,
            Double maxPayloadKg,
            Double maxFlightTimeMin,
            Double currentBatteryPct) {
    }

    public record EnergyEvaluationInput(
            DroneEnergyProfile drone,
            double distanceM,
            double hoverTimeS,
            double payloadKg,
            List<List<Double>> routeCoordinates,
            Double windSpeedMs,
            Double windDirectionDeg,
            Double windGustMs) {
    }

    public record EnergyMessageSpec(
            String code,
            Map<String, Object> params,
            String defaultMessage) {
        public EnergyMessageSpec(String code, String defaultMessage) {
            this(code, Map.of(), defaultMessage);
        }
    }

    public record EnergySolutionSpec(
            SolutionKind kind,
            String label,
            String detail,
            EnergyMessageSpec labelMessage,
            EnergyMessageSpec detailMessage) {
    }

    public record EnergyEvaluationOutput(
            Verdict verdict,
            double marginPct,
            double usableWh,
            double requiredWh,
            double cruiseWh,
            double hoverWh,
            double climbWh,
            double payloadFactor,
            double windFactor,
            String confidence,
            boolean windExceeded,
            List<EnergySolutionSpec> solutions,
            String explanation,
            String explanationSource,
            List<EnergyMessageSpec> explanationMessages) {
    }

    public record SoraInput(
            PopulationDensityClass populationDensityClass,
            Integer groundMitigationScore,
            AirspaceEncounterCategory airspaceEncounterCategory,
            Integer arcStrategicMitigation,
            Double payloadWeightKg,
            Double cruisingAltitudeM,
            Double maxAltitudeM,
            List<List<Double>> plannedRouteCoordinates,
            VisualLineOfSightMode vlosMode,
            Boolean specialOperation,
            FlightType flightType,
            Double droneMaxPayloadKg,
            Double droneBatteryCapacityWh,
            Double droneMtowKg,
            Double droneMaxSpeedMs,
            Double droneCruiseSpeedMs) {
    }

    public record SoraAssessmentResult(
            PopulationDensityClass populationDensityClass,
            int groundMitigationScore,
            AirspaceEncounterCategory airspaceEncounterCategory,
            int arcStrategicMitigationRequested,
            int arcStrategicMitigationApplied,
            double uaWeightKg,
            double characteristicDimensionM,
            double maxSpeedMs,
            double peakAltitudeM,
            VisualLineOfSightMode vlosMode,
            int initialGrc,
            int finalGrc,
            int controlledGroundAreaFloor,
            AirRiskClass initialArc,
            AirRiskClass residualArc,
            SailLevel sailLevel,
            RiskAssessmentLevel summaryRiskLevel,
            boolean certifiedCategoryRequired,
            double adjacentAreaRadiusKm,
            double groundRiskBufferM,
            String tmprLevel,
            Double tmprMaxRiskRatio,
            Map<String, String> keyOsoLevels,
            String vietnamMtowClass,
            String requiredPilotLicense,
            String permitAuthority,
            String supervisionAuthority,
            boolean permitExempt,
            List<String> notes,
            ZonedDateTime assessedAt) {
    }

    public record SpatialEnvelopeInput(
            double crossTrackDistanceM,
            double rawVerticalErrorM,
            double expectedAltitudeM,
            double effectiveVerticalErrorM,
            double effectiveAlt,
            double corridorRadiusM,
            double altitudeBufferM,
            double minSafeAltitudeM,
            Double maxAuthorizedAlt,
            boolean takeoffOrLandingPhase,
            boolean commandedVerticalPhase,
            boolean inContingencyTransition,
            ConformanceStateModels.BreachHysteresisState prevBreach,
            boolean ridFailure,
            boolean timeSyncBreached,
            Double rawDriftSec,
            boolean scheduleOverrun,
            boolean lowBattery,
            Double batteryPct) {
    }

    public record SpatialEnvelopeEvaluation(
            boolean lateralBreached,
            boolean verticalBreached,
            boolean floorBreached,
            boolean ceilingBreached,
            boolean anyVerticalBreach,
            boolean severeVerticalBreach,
            boolean criticalFloorBreach,
            boolean criticalVerticalBreach,
            boolean lateralEmergencyBreach,
            boolean hasTrajectoryBreach,
            List<String> violations,
            ConformanceStatus tentativeStatus,
            ConformanceStateModels.BreachHysteresisState nextHysteresis,
            String conflictType,
            String alertType) {
    }
}
