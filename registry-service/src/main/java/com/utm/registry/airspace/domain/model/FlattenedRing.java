package com.utm.registry.airspace.domain.model;

public record FlattenedRing(
        double[] lons,
        double[] lats,
        double minLat,
        double maxLat,
        double minLon,
        double maxLon) {
}
