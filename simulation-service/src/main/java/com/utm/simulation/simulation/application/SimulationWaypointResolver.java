package com.utm.simulation.simulation.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import com.utm.simulation.simulation.api.viewmodel.client.FlightDetailVm;
import com.utm.simulation.simulation.api.viewmodel.client.WaypointVm;
import com.utm.starter.math.GeoMath;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@Slf4j
public class SimulationWaypointResolver {

    public List<WaypointVm> resolveFlightWaypoints(FlightDetailVm flight) {
        if (flight != null) {
            if (flight.plannedRoute() != null && flight.plannedRoute().coordinates() != null
                    && flight.plannedRoute().coordinates().size() >= 2) {
                double defaultAlt = flight.cruisingAltitudeM() != null ? flight.cruisingAltitudeM() : 50.0;
                List<WaypointVm> structuredWps = flight.waypoints() != null ? flight.waypoints() : List.of();
                List<WaypointVm> extracted = new ArrayList<>();
                for (List<Double> coord : flight.plannedRoute().coordinates()) {
                    if (coord != null && coord.size() >= 2) {
                        double lon = coord.get(0);
                        double lat = coord.get(1);
                        double alt = coord.size() > 2 && coord.get(2) != null ? coord.get(2) : defaultAlt;
                        WaypointVm matched = findMatchingStructuredWaypoint(lat, lon, structuredWps);
                        extracted.add(new WaypointVm(
                                lat,
                                lon,
                                alt,
                                matched != null ? matched.speed() : null,
                                matched != null && matched.hoverDurationSec() != null ? matched.hoverDurationSec() : 0,
                                matched != null ? matched.headingAtWaypoint() : null));
                    }
                }
                if (extracted.size() >= 2) {
                    log.info("Resolved {} trajectory waypoints from Flight Plan '{}' GeoJSON planned_route",
                            extracted.size(), flight.id());
                    return extracted;
                }
            }

            if (flight.waypoints() != null && flight.waypoints().size() >= 2) {
                log.info("Resolved {} trajectory waypoints from Flight Plan '{}' waypoints list",
                        flight.waypoints().size(), flight.id());
                return flight.waypoints();
            }
        }

        throw new BadRequestException(MessageCode.INVALID_SIMULATION_WAYPOINTS, "reason",
                "Flight route has insufficient waypoints (min 2 required)");
    }

    private WaypointVm findMatchingStructuredWaypoint(double lat, double lon, List<WaypointVm> structured) {
        if (structured == null || structured.isEmpty()) {
            return null;
        }
        for (WaypointVm wp : structured) {
            if (wp != null && wp.lat() != null && wp.lon() != null
                    && GeoMath.haversineMeters(lat, lon, wp.lat(), wp.lon()) <= 15.0) {
                return wp;
            }
        }
        return null;
    }
}
