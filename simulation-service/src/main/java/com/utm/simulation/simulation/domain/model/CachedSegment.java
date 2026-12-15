package com.utm.simulation.simulation.domain.model;

public record CachedSegment(
        double horizM,
        double dzM,
        double len3dM,
        double bearingDeg,
        double targetSpeed3dMps,
        double horizSpeedMps,
        double vertSpeedMps,
        boolean isVerticalOnly
) {
}
