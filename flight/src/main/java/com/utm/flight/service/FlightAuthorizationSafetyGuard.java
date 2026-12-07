package com.utm.flight.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.flight.model.Flight;
import com.utm.flight.service.client.AirspaceClientService;
import com.utm.flight.service.client.ConflictClientService;
import com.utm.flight.viewmodel.client.AirspacePathCheckResultVm;
import com.utm.flight.viewmodel.client.AirspacePathCheckResultVm.AirspacePathViolationVm;
import com.utm.flight.viewmodel.client.TrajectoryConflictCheckResultClientVm;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

final class FlightAuthorizationSafetyGuard {

    private FlightAuthorizationSafetyGuard() {
    }

    static void validateAirspaceCompliance(AirspaceClientService airspaceClientService, Flight flight) {
        validateAirspaceCompliance(
                airspaceClientService,
                flight,
                flight != null ? flight.getScheduledDeparture() : null,
                flight != null ? flight.getScheduledArrival() : null);
    }

    static void validateAirspaceCompliance(
            AirspaceClientService airspaceClientService,
            Flight flight,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd) {
        if (airspaceClientService == null || flight == null || flight.getPlannedRoute() == null) {
            return;
        }
        List<List<Double>> coords = flight.getPlannedRoute().coordinates();
        if (coords == null || coords.size() < 2) {
            return;
        }

        AirspacePathCheckResultVm result = (windowStart != null || windowEnd != null)
                ? airspaceClientService.checkPath(
                        coords,
                        flight.getCruisingAltitudeM(),
                        windowStart,
                        windowEnd)
                : airspaceClientService.checkPath(coords, flight.getCruisingAltitudeM());

        if (result == null || result.safe() || result.violations() == null) {
            return;
        }

        List<AirspacePathViolationVm> blockingViolations = result.violations().stream()
                .filter(Objects::nonNull)
                .filter(AirspacePathViolationVm::isBlockingAuthorization)
                .toList();

        if (!blockingViolations.isEmpty()) {
            String summary = blockingViolations.stream()
                    .map(v -> v.zoneName() != null ? v.zoneName() : v.reason())
                    .filter(Objects::nonNull)
                    .distinct()
                    .reduce((a, b) -> a + ", " + b)
                    .orElse("NO_FLY_ZONE");
            throw new BadRequestException(MessageCode.AIRSPACE_VIOLATION, "zones", summary);
        }
    }

    static List<String> validateStrategicTrajectoryDeconfliction(ConflictClientService conflictClientService, Flight flight) {
        if (conflictClientService == null || flight == null) {
            return List.of();
        }
        Optional<TrajectoryConflictCheckResultClientVm> checkOpt = conflictClientService.checkTrajectory4D(flight);
        if (checkOpt.isEmpty()) {
            return List.of();
        }
        TrajectoryConflictCheckResultClientVm check = checkOpt.get();
        if (!check.clear()) {
            throw new BadRequestException(MessageCode.TRAJECTORY_CONFLICT_DETECTED,
                    "recommendation", check.recommendation() != null
                            ? check.recommendation()
                            : "4D trajectory separation conflict detected with another active or authorized flight");
        }
        return check.preemptedFlightIds() != null ? check.preemptedFlightIds() : List.of();
    }
}
