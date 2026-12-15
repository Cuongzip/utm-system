package com.utm.simulation.simulation.domain.model;

public record SimulationWaypoint(
        double lat,
        double lon,
        double alt,
        Double speed,
        Integer hoverDurationSec,
        Double headingAtWaypoint
) {
    public SimulationWaypoint(double lat, double lon, double alt) {
        this(lat, lon, alt, null, 0, null);
    }

    public SimulationWaypoint(double lat, double lon, double alt, Double speed) {
        this(lat, lon, alt, speed, 0, null);
    }
}
