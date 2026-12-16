package com.utm.flightops.flight.infrastructure.persistence.entity;

import com.utm.flightops.flight.domain.model.GeoJsonLineString;

import java.util.List;

final class FlightRouteBounds {

    private FlightRouteBounds() {
    }

    static void applyTo(Flight flight) {
        if (flight == null) {
            return;
        }
        double[] bounds = { Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY,
                Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY };
        accumulate(flight.getPlannedRoute(), bounds);
        accumulate(flight.getContingencyRoute(), bounds);
        if (Double.isFinite(bounds[0])) {
            flight.setRouteMinLat(bounds[0]);
            flight.setRouteMaxLat(bounds[1]);
            flight.setRouteMinLon(bounds[2]);
            flight.setRouteMaxLon(bounds[3]);
        } else {
            flight.setRouteMinLat(null);
            flight.setRouteMaxLat(null);
            flight.setRouteMinLon(null);
            flight.setRouteMaxLon(null);
        }
    }

    private static void accumulate(GeoJsonLineString route, double[] bounds) {
        if (route == null || route.coordinates() == null) {
            return;
        }
        for (List<Double> coord : route.coordinates()) {
            if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                continue;
            }
            double lon = coord.get(0);
            double lat = coord.get(1);
            if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0
                    || !Double.isFinite(lon) || lon < -180.0 || lon > 180.0) {
                continue;
            }
            if (lat < bounds[0]) bounds[0] = lat;
            if (lat > bounds[1]) bounds[1] = lat;
            if (lon < bounds[2]) bounds[2] = lon;
            if (lon > bounds[3]) bounds[3] = lon;
        }
    }
}
