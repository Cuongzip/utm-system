package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;

import java.util.List;
import java.util.Map;

final class ConformanceOutcomeModels {

    private ConformanceOutcomeModels() {
    }

    record ConflictNotice(
            Flight flight,
            FlightConformance conformance,
            TelemetryBriefVm telemetry,
            String message,
            String conflictType,
            String alertType) {
    }

    record EmergencyNotice(
            Flight flight,
            String emergencyType,
            String severity,
            String message,
            TelemetryBriefVm telemetry,
            Map<String, Object> detectionData) {
    }

    record ExternalLandingCompletion(
            String flightId,
            FlightStatus status,
            String departureHubId,
            String arrivalHubId,
            Double latitude,
            Double longitude,
            List<List<Double>> plannedCoords,
            List<List<Double>> contingencyCoords) {
    }

    record EvaluationOutcome(
            Flight flight,
            FlightConformance conformance,
            List<ConflictNotice> conflictNotices,
            List<EmergencyNotice> emergencyNotices,
            Integer reachedWaypointIndex,
            boolean waitForConfirmation,
            boolean recoveredToConformant,
            ExternalLandingCompletion landingCompletion) {
        EvaluationOutcome(
                Flight flight,
                FlightConformance conformance,
                List<ConflictNotice> conflictNotices,
                List<EmergencyNotice> emergencyNotices,
                Integer reachedWaypointIndex) {
            this(flight, conformance, conflictNotices, emergencyNotices, reachedWaypointIndex, false, false, null);
        }
    }
}
