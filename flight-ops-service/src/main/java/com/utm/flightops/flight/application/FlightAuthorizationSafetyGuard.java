package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm.AirspacePathViolationVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.model.FlightDomainModels.HubPadInterval;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;

import java.time.ZonedDateTime;
import java.util.ArrayList;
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

    static List<String> validateStrategicTrajectoryDeconfliction(LocalTrajectory4DChecker trajectory4DChecker, Flight flight) {
        if (trajectory4DChecker == null || flight == null) {
            return List.of();
        }
        Optional<TrajectoryDeconflictionResult> checkOpt = trajectory4DChecker.checkTrajectory4D(flight);
        if (checkOpt.isEmpty()) {
            return List.of();
        }
        TrajectoryDeconflictionResult check = checkOpt.get();
        if (!check.clear()) {
            throw new BadRequestException(MessageCode.TRAJECTORY_CONFLICT_DETECTED,
                    "recommendation", check.recommendation() != null
                            ? check.recommendation()
                            : "4D trajectory separation conflict detected with another active or authorized flight");
        }
        return check.preemptedFlightIds() != null ? check.preemptedFlightIds() : List.of();
    }

    static void validateHubCapacity(
            FlightRepository flightRepository,
            FlightStateMachine stateMachine,
            Flight flight,
            String hubId,
            HubBriefVm hub,
            boolean departure) {
        if (hub == null || hubId == null || hubId.isBlank()) {
            return;
        }
        Integer maxCap = hub.maxSimultaneousDrones();
        if (maxCap == null || maxCap <= 0) {
            return;
        }
        HubPadInterval candidateWindow;
        ZonedDateTime queryRefStart;
        ZonedDateTime queryRefEnd;
        if (departure) {
            if (flight.getScheduledDeparture() == null) {
                if (flightRepository.countByDepartureHubIdAndStatusIn(
                        hubId, FlightStateMachine.CAPACITY_CONFLICT_STATUSES) >= maxCap) {
                    throw new BadRequestException(MessageCode.HUB_CAPACITY_EXCEEDED, "hubId", hubId);
                }
                return;
            }
            candidateWindow = stateMachine.computeDeparturePadWindow(flight.getScheduledDeparture());
            queryRefStart = flight.getScheduledDeparture().minusMinutes(FlightStateMachine.HUB_DEPARTURE_PREP_MINUTES);
            queryRefEnd = flight.getScheduledDeparture().plusMinutes(FlightStateMachine.HUB_DEPARTURE_CLIMB_MINUTES);
        } else {
            if (flight.getScheduledArrival() == null) {
                if (flightRepository.countByArrivalHubIdAndStatusIn(
                        hubId, FlightStateMachine.CAPACITY_CONFLICT_STATUSES) >= maxCap) {
                    throw new BadRequestException(MessageCode.HUB_CAPACITY_EXCEEDED, "hubId", hubId);
                }
                return;
            }
            long arrTurnaroundMin = flight.getMinimumTurnaroundMinutes() != null && flight.getMinimumTurnaroundMinutes() > 0
                    ? flight.getMinimumTurnaroundMinutes()
                    : FlightStateMachine.HUB_DEFAULT_ARRIVAL_TURNAROUND_MINUTES;
            candidateWindow = stateMachine.computeArrivalPadWindow(
                    flight.getScheduledArrival(), flight.getMinimumTurnaroundMinutes());
            queryRefStart = flight.getScheduledArrival().minusMinutes(FlightStateMachine.HUB_ARRIVAL_APPROACH_MINUTES);
            queryRefEnd = flight.getScheduledArrival().plusMinutes(arrTurnaroundMin);
        }

        List<Flight> nearbyFlights = flightRepository.findHubFlightsInWindow(
                hubId, FlightStateMachine.CAPACITY_CONFLICT_STATUSES,
                queryRefStart.minusMinutes(FlightStateMachine.HUB_CAPACITY_QUERY_PADDING_MINUTES),
                queryRefEnd.plusMinutes(FlightStateMachine.HUB_CAPACITY_QUERY_PADDING_MINUTES),
                flight.getId());
        if (nearbyFlights == null || nearbyFlights.isEmpty()) {
            return;
        }
        List<HubPadInterval> peerIntervals = new ArrayList<>(nearbyFlights.size() * 2);
        for (Flight other : nearbyFlights) {
            if (other == null) continue;
            if (hubId.equals(other.getDepartureHubId()) && other.getScheduledDeparture() != null) {
                peerIntervals.add(stateMachine.computeDeparturePadWindow(other.getScheduledDeparture()));
            }
            if (hubId.equals(other.getArrivalHubId()) && other.getScheduledArrival() != null) {
                peerIntervals.add(stateMachine.computeArrivalPadWindow(
                        other.getScheduledArrival(), other.getMinimumTurnaroundMinutes()));
            }
        }
        int peak = stateMachine.computePeakHubPadOccupancy(candidateWindow.start(), candidateWindow.end(), peerIntervals);
        if (peak >= maxCap) {
            throw new BadRequestException(MessageCode.HUB_CAPACITY_EXCEEDED, "hubId", hubId);
        }
    }
}
