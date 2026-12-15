package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm;
import com.utm.flightops.flight.domain.model.FeasibilityConstants;
import com.utm.flightops.flight.domain.model.FlightDomainModels.DroneEnergyProfile;
import com.utm.flightops.flight.domain.model.FlightDomainModels.HubAnchorPoint;
import com.utm.flightops.flight.domain.model.FlightDomainModels.WaypointCoord;
import com.utm.flightops.flight.domain.model.FlightWaypoint;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Slf4j
final class FlightRouteAndTelemetrySupport {

    private FlightRouteAndTelemetrySupport() {
    }

    record TelemetryCompletionSnapshot(GeoJsonLineString actualRoute, Double endingBatteryPct) {
    }

    static TelemetryCompletionSnapshot fetchTelemetryCompletionSnapshot(
            TelemetryClientService telemetryClientService, Flight flight) {
        if (telemetryClientService == null) {
            return new TelemetryCompletionSnapshot(null, null);
        }
        GeoJsonLineString computedRoute = null;
        Double endingBattery = null;
        try {
            List<TelemetryBriefVm> track = telemetryClientService.getFlightTrack(flight.getId());
            if (track != null && !track.isEmpty()) {
                for (int i = track.size() - 1; i >= 0; i--) {
                    if (track.get(i).batteryPercentage() != null) {
                        endingBattery = track.get(i).batteryPercentage();
                        break;
                    }
                }
                if (isRouteEmpty(flight.getActualRoute()) && track.size() >= 2) {
                    List<List<Double>> coords = track.stream()
                            .filter(t -> t.longitude() != null && t.latitude() != null)
                            .map(t -> List.of(t.longitude(), t.latitude(),
                                    Objects.requireNonNullElse(t.getEffectiveAltitudeAgl(), 0.0)))
                            .toList();
                    if (coords.size() >= 2) {
                        computedRoute = GeoJsonLineString.of(coords);
                    }
                }
            }
            if (endingBattery == null && flight.getEndingBatteryPct() == null) {
                endingBattery = telemetryClientService.getLatestFlightTelemetry(flight.getId())
                        .map(TelemetryBriefVm::batteryPercentage)
                        .orElse(null);
            }
        } catch (Exception ex) {
            log.warn("Failed to populate actualRoute / endingBattery from telemetry for flight {}: {}",
                    flight.getId(), ex.getMessage());
        }
        return new TelemetryCompletionSnapshot(computedRoute, endingBattery);
    }

    static void applyTelemetrySnapshot(Flight target, TelemetryCompletionSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        if (snapshot.endingBatteryPct() != null) {
            target.setEndingBatteryPct(snapshot.endingBatteryPct());
        }
        if (snapshot.actualRoute() != null && isRouteEmpty(target.getActualRoute())) {
            target.setActualRoute(snapshot.actualRoute());
        }
    }

    static boolean isRouteEmpty(GeoJsonLineString route) {
        return route == null || route.coordinates() == null || route.coordinates().size() < 2;
    }

    static List<List<Double>> parseRouteCoordinates(GeoJsonLineString route) {
        return route != null && route.coordinates() != null ? route.coordinates() : List.of();
    }

    static boolean hasValidCoordinates(HubBriefVm hub) {
        return hub != null && hub.location() != null
                && hub.location().lat() != null && hub.location().lng() != null;
    }

    static HubAnchorPoint toHubAnchor(HubBriefVm hub) {
        return hasValidCoordinates(hub)
                ? new HubAnchorPoint(hub.location().lat(), hub.location().lng())
                : null;
    }

    static List<WaypointCoord> toWaypointCoords(List<FlightWaypointVm> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return List.of();
        }
        List<WaypointCoord> coords = new ArrayList<>(waypoints.size());
        for (FlightWaypointVm wp : waypoints) {
            if (wp != null && wp.latitude() != null && wp.longitude() != null) {
                coords.add(new WaypointCoord(wp.latitude(), wp.longitude(), wp.altitude()));
            }
        }
        return coords;
    }

    static DroneEnergySpecVm toDroneEnergySpec(DroneBriefVm drone) {
        return new DroneEnergySpecVm(
                drone.batteryCapacityWh(),
                drone.hoverPowerW(),
                drone.cruisePowerW(),
                drone.cruiseSpeedMs(),
                drone.batteryHealthPct(),
                drone.windToleranceMs(),
                drone.maxPayload(),
                drone.maxFlightTimeMin(),
                drone.currentBatteryPct());
    }

    static DroneEnergyProfile toDroneEnergyProfile(DroneBriefVm drone) {
        if (drone == null) {
            return null;
        }
        return new DroneEnergyProfile(
                drone.batteryCapacityWh(),
                drone.hoverPowerW(),
                drone.cruisePowerW(),
                drone.cruiseSpeedMs(),
                drone.batteryHealthPct(),
                drone.windToleranceMs(),
                drone.maxPayload(),
                drone.maxFlightTimeMin(),
                drone.currentBatteryPct());
    }

    static DroneEnergySpecVm defaultDroneEnergySpec() {
        return new DroneEnergySpecVm(
                500.0,
                FeasibilityConstants.DEFAULT_HOVER_POWER_W,
                FeasibilityConstants.DEFAULT_CRUISE_POWER_W,
                FeasibilityConstants.DEFAULT_CRUISE_SPEED_MS,
                FeasibilityConstants.DEFAULT_BATTERY_HEALTH_PCT,
                FeasibilityConstants.DEFAULT_WIND_TOLERANCE_MS,
                FeasibilityConstants.DEFAULT_MAX_PAYLOAD_KG,
                FeasibilityConstants.DEFAULT_MAX_FLIGHT_TIME_MIN);
    }

    static boolean hasWaypointFeasibilityChange(List<FlightWaypoint> prev, List<FlightWaypointVm> next) {
        if (next == null) {
            return false;
        }
        int prevSize = prev != null ? prev.size() : 0;
        if (prevSize != next.size()) {
            return true;
        }
        for (int i = 0; i < next.size(); i++) {
            FlightWaypoint oldWp = prev.get(i);
            FlightWaypointVm newWp = next.get(i);
            if (oldWp == null && newWp == null) {
                continue;
            }
            if (oldWp == null || newWp == null) {
                return true;
            }
            double oldDelta = oldWp.payloadDeltaKg() != null ? oldWp.payloadDeltaKg() : 0.0;
            double newDelta = newWp.payloadDeltaKg() != null ? newWp.payloadDeltaKg() : 0.0;
            if (!Objects.equals(oldWp.latitude(), newWp.latitude())
                    || !Objects.equals(oldWp.longitude(), newWp.longitude())
                    || !Objects.equals(oldWp.altitude(), newWp.altitude())
                    || !Objects.equals(
                            resolveHoverDurationSec(oldWp.hoverDurationSec(), oldWp.actions()),
                            resolveHoverDurationSec(newWp.hoverDurationSec(), newWp.actions()))
                    || Double.compare(oldDelta, newDelta) != 0) {
                return true;
            }
        }
        return false;
    }

    static double resolveHoverDurationSec(Integer hoverDurationSec, Map<String, Object> actions) {
        if (hoverDurationSec != null && hoverDurationSec > 0) {
            return hoverDurationSec.doubleValue();
        }
        if (actions != null) {
            Object raw = actions.get("durationS");
            if (raw == null) {
                raw = actions.get("hoverDurationSec");
            }
            if (raw instanceof Number n && n.doubleValue() > 0) {
                return n.doubleValue();
            }
        }
        return 0.0;
    }

    static double extractTotalHoverSeconds(List<FlightWaypointVm> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        for (FlightWaypointVm wp : waypoints) {
            if (wp != null) {
                total += resolveHoverDurationSec(wp.hoverDurationSec(), wp.actions());
            }
        }
        return total;
    }
}
