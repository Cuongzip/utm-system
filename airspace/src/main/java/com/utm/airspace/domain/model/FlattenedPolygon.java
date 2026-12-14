package com.utm.airspace.domain.model;

public record FlattenedPolygon(
        FlattenedRing exterior,
        FlattenedRing[] holes,
        double[] bbox) {
}
