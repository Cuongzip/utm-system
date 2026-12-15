package com.utm.flightops.flight.application;

import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.flight.api.CreateFlightCommand;
import com.utm.flightops.flight.api.FlightBriefSummary;
import com.utm.flightops.flight.api.FlightCommandPort;
import com.utm.flightops.flight.api.FlightLegPlanUpdate;
import com.utm.flightops.flight.api.FlightQueryPort;
import com.utm.flightops.flight.api.FlightWaypointInput;
import com.utm.flightops.flight.api.viewmodel.flight.FlightAbortVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightPutVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm;
import com.utm.flightops.flight.api.viewmodel.flight.GeoJsonLineStringVm;
import com.utm.flightops.flight.domain.model.FlightOperationMode;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.LostC2LinkProcedure;
import com.utm.flightops.flight.domain.model.OperationCategory;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
@Slf4j
public class FlightCommandPortAdapter implements FlightCommandPort, FlightQueryPort {

    private final FlightService flightService;

    public FlightCommandPortAdapter(FlightService flightService) {
        this.flightService = flightService;
    }

    @Override
    public Optional<FlightBriefSummary> createFlight(CreateFlightCommand cmd) {
        if (cmd == null) {
            return Optional.empty();
        }
        try {
            GeoJsonLineStringVm routeVm = (cmd.plannedRouteCoordinates() != null && !cmd.plannedRouteCoordinates().isEmpty())
                    ? new GeoJsonLineStringVm("LineString", cmd.plannedRouteCoordinates())
                    : null;
            FlightPostVm postVm = new FlightPostVm(
                    cmd.flightNumber(),
                    cmd.droneId(),
                    cmd.departureHubId(),
                    cmd.arrivalHubId(),
                    cmd.pilotId(),
                    cmd.scheduledDeparture(),
                    cmd.scheduledArrival(),
                    cmd.cruisingAltitudeM(),
                    cmd.notes(),
                    cmd.executionId(),
                    routeVm,
                    toWaypointVms(cmd.waypoints()),
                    cmd.missionId(),
                    cmd.legIndex(),
                    cmd.totalLegs(),
                    cmd.dependsOnFlightId(),
                    cmd.payloadWeightKg(),
                    FlightType.fromValue(cmd.flightType()),
                    FlightOperationMode.fromValue(cmd.operationMode()),
                    null,
                    null,
                    null,
                    null,
                    null,
                    cmd.expectedInitialBatteryPct(),
                    cmd.minimumTurnaroundMinutes(),
                    cmd.arrivalStopoverType(),
                    null,
                    null,
                    OperationCategory.fromValue(cmd.operationCategory()),
                    VisualLineOfSightMode.fromValue(cmd.vlosMode()),
                    LostC2LinkProcedure.fromValue(cmd.lostC2LinkProcedure()),
                    null,
                    null,
                    null,
                    null,
                    null,
                    cmd.priority(),
                    cmd.specialOperation(),
                    null,
                    null,
                    null,
                    null);
            FlightVm created = flightService.createFlight(postVm);
            return Optional.ofNullable(toSummary(created));
        } catch (Exception ex) {
            log.error("In-process createFlight failed for flightNumber={}: {}", cmd.flightNumber(), ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public boolean abortFlight(String flightId, String reason) {
        if (flightId == null || flightId.isBlank()) {
            return false;
        }
        try {
            String effectiveReason = (reason != null && !reason.isBlank()) ? reason : "Mission execution aborted";
            flightService.abortFlight(flightId.trim(), new FlightAbortVm(effectiveReason));
            return true;
        } catch (Exception ex) {
            log.warn("In-process abortFlight failed for {}: {}", flightId, ex.getMessage());
            return false;
        }
    }

    @Override
    public boolean reassignFlightDrone(String flightId, String newDroneId) {
        if (flightId == null || flightId.isBlank() || newDroneId == null || newDroneId.isBlank()) {
            return false;
        }
        return updateFlightLegPlan(flightId, FlightLegPlanUpdate.forDrone(newDroneId.trim()));
    }

    @Override
    public boolean updateFlightLegPlan(String flightId, FlightLegPlanUpdate update) {
        if (flightId == null || flightId.isBlank() || update == null) {
            return false;
        }
        if (update.droneId() == null && update.departureHubId() == null && update.dependsOnFlightId() == null) {
            return false;
        }
        try {
            FlightPutVm putVm = new FlightPutVm(
                    update.droneId(),
                    update.departureHubId(),
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    update.dependsOnFlightId(),
                    null,
                    null,
                    null,
                    null,
                    null);
            flightService.updateFlight(flightId.trim(), putVm);
            return true;
        } catch (Exception ex) {
            log.warn("In-process updateFlightLegPlan failed for {}: {}", flightId, ex.getMessage());
            return false;
        }
    }

    @Override
    public Optional<FlightBriefSummary> findFlightById(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(toSummary(flightService.getFlightById(flightId.trim())));
        } catch (NotFoundException ex) {
            return Optional.empty();
        }
    }

    private static List<FlightWaypointVm> toWaypointVms(List<FlightWaypointInput> inputs) {
        if (inputs == null) {
            return null;
        }
        return inputs.stream()
                .map(wp -> new FlightWaypointVm(
                        wp.sequence(),
                        wp.name(),
                        wp.latitude(),
                        wp.longitude(),
                        wp.altitude(),
                        wp.actions(),
                        wp.conditions(),
                        wp.waypointType(),
                        wp.hubId(),
                        wp.stopoverType(),
                        wp.speedToWaypoint(),
                        wp.headingAtWaypoint(),
                        wp.turnRadius(),
                        wp.hoverDurationSec(),
                        wp.waitForConfirmation(),
                        wp.payloadDeltaKg()))
                .toList();
    }

    private static FlightBriefSummary toSummary(FlightVm vm) {
        if (vm == null) {
            return null;
        }
        return new FlightBriefSummary(
                vm.id(),
                vm.flightNumber(),
                vm.droneId(),
                vm.pilotId(),
                vm.status() != null ? vm.status().getValue() : null,
                vm.authorizationStatus() != null ? vm.authorizationStatus().getValue() : null);
    }
}
