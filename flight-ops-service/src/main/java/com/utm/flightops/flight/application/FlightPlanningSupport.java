package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityCheckPostVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityResultVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPutVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.HubRouteAnchoringEngine;
import com.utm.flightops.flight.domain.model.FlightDomainModels.HubAnchorPoint;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.commonlibrary.exception.NotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
final class FlightPlanningSupport {

    private FlightPlanningSupport() {
    }

    static void validateScheduleAndLimits(
            FlightStateMachine stateMachine,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            int waypointCount,
            int routeCount) {
        if (!stateMachine.isScheduleWindowValid(scheduledDeparture, scheduledArrival)) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_SCHEDULE);
        }
        if (!stateMachine.isWithinStrategicHorizon(scheduledDeparture, scheduledArrival, ZonedDateTime.now())) {
            throw new BadRequestException(MessageCode.FLIGHT_PLAN_HORIZON_EXCEEDED,
                    "maxDays", String.valueOf(FlightStateMachine.OI_MAX_PLAN_HORIZON_DAYS));
        }
        if (stateMachine.exceedsStrategicVertexLimit(waypointCount, routeCount)) {
            throw new BadRequestException(MessageCode.FLIGHT_ROUTE_VERTICES_EXCEEDED,
                    "maxVertices", String.valueOf(FlightStateMachine.OI_MAX_VERTICES),
                    "count", String.valueOf(Math.max(waypointCount, routeCount)));
        }
    }

    static void validateDroneScheduleAvailability(
            FlightRepository flightRepository,
            String droneId,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            Integer minimumTurnaroundMinutes,
            String excludeFlightId) {
        if (droneId == null || scheduledDeparture == null || scheduledArrival == null) {
            return;
        }
        int turnaroundMin = minimumTurnaroundMinutes != null && minimumTurnaroundMinutes > 0
                ? minimumTurnaroundMinutes
                : 0;
        ZonedDateTime effectiveStart = turnaroundMin > 0
                ? scheduledDeparture.minusMinutes(turnaroundMin)
                : scheduledDeparture;
        List<Flight> overlapping = flightRepository.findOverlappingFlights(
                droneId, FlightStateMachine.SCHEDULE_CONFLICT_STATUSES, effectiveStart, scheduledArrival, excludeFlightId);
        if (overlapping != null && !overlapping.isEmpty()) {
            throw new BadRequestException(MessageCode.DRONE_SCHEDULE_CONFLICT, "droneId", droneId);
        }
        List<Flight> existingDroneFlights = flightRepository.findByDroneId(droneId);
        if (existingDroneFlights != null && !existingDroneFlights.isEmpty()) {
            for (Flight existing : existingDroneFlights) {
                if (existing == null || existing.getStatus() == null
                        || !FlightStateMachine.SCHEDULE_CONFLICT_STATUSES.contains(existing.getStatus())
                        || (excludeFlightId != null && excludeFlightId.equals(existing.getId()))
                        || existing.getScheduledDeparture() == null
                        || existing.getScheduledArrival() == null) {
                    continue;
                }
                int existingTurnaround = existing.getMinimumTurnaroundMinutes() != null
                        && existing.getMinimumTurnaroundMinutes() > 0
                                ? existing.getMinimumTurnaroundMinutes()
                                : 0;
                ZonedDateTime existingStart = existingTurnaround > 0
                        ? existing.getScheduledDeparture().minusMinutes(existingTurnaround)
                        : existing.getScheduledDeparture();
                if (existingStart.isBefore(scheduledArrival)
                        && existing.getScheduledArrival().isAfter(effectiveStart)) {
                    throw new BadRequestException(MessageCode.DRONE_SCHEDULE_CONFLICT, "droneId", droneId);
                }
            }
        }
    }

    static GeoJsonLineString buildPlannedRoute(
            HubRouteAnchoringEngine anchoringEngine,
            FlightPostVm postVm,
            HubBriefVm depHub,
            HubBriefVm arrHub) {
        HubAnchorPoint depAnchor = FlightRouteAndTelemetrySupport.toHubAnchor(depHub);
        HubAnchorPoint arrAnchor = FlightRouteAndTelemetrySupport.toHubAnchor(arrHub);
        if (postVm.plannedRoute() != null && postVm.plannedRoute().coordinates() != null
                && !postVm.plannedRoute().coordinates().isEmpty()) {
            GeoJsonLineString anchoredRoute = anchoringEngine.ensureVerticalHubShafts(
                    postVm.plannedRoute().coordinates(), depAnchor, arrAnchor, postVm.cruisingAltitudeM());
            if (!FlightRouteAndTelemetrySupport.isRouteEmpty(anchoredRoute)) {
                return anchoredRoute;
            }
        }
        if (postVm.waypoints() != null && !postVm.waypoints().isEmpty()) {
            List<List<Double>> anchored = anchoringEngine.anchorWaypointsWithHubs(
                    FlightRouteAndTelemetrySupport.toWaypointCoords(postVm.waypoints()),
                    depAnchor, arrAnchor, postVm.cruisingAltitudeM());
            if (anchored.size() >= 2) {
                return GeoJsonLineString.of(anchored);
            }
        }
        return GeoJsonLineString.of(anchoringEngine.anchorWaypointsWithHubs(
                List.of(), depAnchor, arrAnchor, postVm.cruisingAltitudeM()));
    }

    static void runAutomaticPreFlightFeasibility(
            FeasibilityService feasibilityService,
            Flight savedFlight,
            List<FlightWaypointVm> waypoints,
            DroneBriefVm preloadedDrone) {
        if (feasibilityService == null || savedFlight.getId() == null) {
            return;
        }
        try {
            double totalHoverS = FlightRouteAndTelemetrySupport.extractTotalHoverSeconds(waypoints);
            double payloadKg = savedFlight.getPayloadWeightKg() != null ? savedFlight.getPayloadWeightKg() : 0.0;
            FeasibilityResultVm result = feasibilityService.checkFeasibility(
                    savedFlight.getId(),
                    new FeasibilityCheckPostVm(payloadKg, null, null, totalHoverS > 0 ? totalHoverS : null),
                    preloadedDrone,
                    true);
            if (result != null && result.verdict() != null) {
                savedFlight.setFeasibilityVerdict(result.verdict());
            }
        } catch (Exception ex) {
            log.warn("Auto pre-flight feasibility evaluation skipped for flight {}: {}",
                    savedFlight.getId(), ex.getMessage());
        }
    }

    record UpdateRefs(DroneBriefVm drone, HubBriefVm depHub, HubBriefVm arrHub) {
    }

    static UpdateRefs resolveUpdateReferences(
            FlightRepository flightRepository,
            DroneClientService droneClientService,
            HubClientService hubClientService,
            Flight flight,
            FlightPutVm putVm,
            ZonedDateTime targetDep,
            ZonedDateTime targetArr) {
        boolean hasNewDrone = putVm.droneId() != null && !putVm.droneId().isBlank();
        String targetDroneId = hasNewDrone ? putVm.droneId().trim() : flight.getDroneId();
        boolean hasNewDepHub = putVm.departureHubId() != null && !putVm.departureHubId().isBlank();
        boolean hasNewArrHub = putVm.arrivalHubId() != null && !putVm.arrivalHubId().isBlank();
        String targetDepHubId = hasNewDepHub ? putVm.departureHubId().trim() : flight.getDepartureHubId();
        String targetArrHubId = hasNewArrHub ? putVm.arrivalHubId().trim() : flight.getArrivalHubId();
        boolean needsHubResolution = hasNewDepHub || hasNewArrHub
                || (putVm.plannedRoute() != null && putVm.plannedRoute().coordinates() != null
                        && !putVm.plannedRoute().coordinates().isEmpty())
                || (putVm.waypoints() != null && putVm.waypoints().size() >= 2);
        boolean fetchDepUpfront = needsHubResolution
                && (hasNewDepHub || (!hasNewArrHub && targetDepHubId != null && !targetDepHubId.isBlank()));
        boolean fetchArrUpfront = needsHubResolution
                && (hasNewArrHub || (!hasNewDepHub && targetArrHubId != null && !targetArrHubId.isBlank()));

        SecurityContext callerContext = SecurityContextHolder.getContext();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<Optional<DroneBriefVm>> droneFuture = (droneClientService != null && targetDroneId != null)
                    ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                            () -> droneClientService.getDroneById(targetDroneId)), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<HubBriefVm>> depHubFuture = fetchDepUpfront
                    ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                            () -> hubClientService.getHubById(targetDepHubId)), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<HubBriefVm>> arrHubFuture = fetchArrUpfront
                    ? (fetchDepUpfront && Objects.equals(targetArrHubId, targetDepHubId)
                            ? depHubFuture
                            : CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                                    () -> hubClientService.getHubById(targetArrHubId)), executor))
                    : CompletableFuture.completedFuture(Optional.empty());

            Optional<DroneBriefVm> droneOpt = FlightApplicationSupport.joinUnchecked(droneFuture);
            if (hasNewDrone && droneOpt.isEmpty()) {
                throw new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", targetDroneId);
            }
            if (putVm.droneId() != null || putVm.scheduledDeparture() != null || putVm.scheduledArrival() != null) {
                validateDroneScheduleAvailability(flightRepository, targetDroneId, targetDep, targetArr,
                        flight.getMinimumTurnaroundMinutes(), flight.getId());
            }
            HubBriefVm resolvedDep = null;
            HubBriefVm resolvedArr = null;
            if (needsHubResolution) {
                if (fetchDepUpfront) {
                    Optional<HubBriefVm> depOpt = FlightApplicationSupport.joinUnchecked(depHubFuture);
                    if (hasNewDepHub && depOpt.isEmpty()) {
                        throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", targetDepHubId);
                    }
                    resolvedDep = depOpt.orElse(null);
                }
                if (fetchArrUpfront) {
                    Optional<HubBriefVm> arrOpt = FlightApplicationSupport.joinUnchecked(arrHubFuture);
                    if (hasNewArrHub && arrOpt.isEmpty()) {
                        throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", targetArrHubId);
                    }
                    resolvedArr = arrOpt.orElse(null);
                }
                if (!fetchDepUpfront && targetDepHubId != null && !targetDepHubId.isBlank()) {
                    resolvedDep = Objects.equals(targetDepHubId, targetArrHubId)
                            ? resolvedArr
                            : hubClientService.getHubById(targetDepHubId).orElse(null);
                }
                if (!fetchArrUpfront && targetArrHubId != null && !targetArrHubId.isBlank()) {
                    resolvedArr = Objects.equals(targetArrHubId, targetDepHubId)
                            ? resolvedDep
                            : hubClientService.getHubById(targetArrHubId).orElse(null);
                }
            }
            return new UpdateRefs(droneOpt.orElse(null), resolvedDep, resolvedArr);
        }
    }

    static void applyUpdatedRoutes(
            HubRouteAnchoringEngine anchoringEngine,
            FlightMapper flightMapper,
            Flight target,
            FlightPutVm putVm,
            HubBriefVm depHub,
            HubBriefVm arrHub) {
        HubAnchorPoint depAnchor = FlightRouteAndTelemetrySupport.toHubAnchor(depHub);
        HubAnchorPoint arrAnchor = FlightRouteAndTelemetrySupport.toHubAnchor(arrHub);
        if (putVm.plannedRoute() != null && putVm.plannedRoute().coordinates() != null
                && !putVm.plannedRoute().coordinates().isEmpty()) {
            target.setPlannedRoute(anchoringEngine.ensureVerticalHubShafts(
                    putVm.plannedRoute().coordinates(), depAnchor, arrAnchor, target.getCruisingAltitudeM()));
        } else if (putVm.plannedRoute() != null) {
            target.setPlannedRoute(GeoJsonLineString.of(putVm.plannedRoute().coordinates()));
        } else if (putVm.waypoints() != null && putVm.waypoints().size() >= 2) {
            List<List<Double>> anchored = anchoringEngine.anchorWaypointsWithHubs(
                    FlightRouteAndTelemetrySupport.toWaypointCoords(putVm.waypoints()),
                    depAnchor, arrAnchor, target.getCruisingAltitudeM());
            if (anchored.size() >= 2) {
                target.setPlannedRoute(GeoJsonLineString.of(anchored));
            }
        } else if (putVm.departureHubId() != null || putVm.arrivalHubId() != null) {
            List<FlightWaypointVm> existingWps = target.getWaypoints() != null
                    ? flightMapper.toWaypointVms(target.getWaypoints())
                    : List.of();
            List<List<Double>> anchored = anchoringEngine.anchorWaypointsWithHubs(
                    FlightRouteAndTelemetrySupport.toWaypointCoords(existingWps != null ? existingWps : List.of()),
                    depAnchor, arrAnchor, target.getCruisingAltitudeM());
            if (anchored.size() >= 2) {
                target.setPlannedRoute(GeoJsonLineString.of(anchored));
            }
        }
        if (putVm.actualRoute() != null) {
            target.setActualRoute(GeoJsonLineString.of(putVm.actualRoute().coordinates()));
        }
    }
}
