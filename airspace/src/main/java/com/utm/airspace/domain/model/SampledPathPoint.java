package com.utm.airspace.domain.model;

public record SampledPathPoint(
        double lat,
        double lon,
        double alt,
        int segmentIndex,
        double distanceFromStartM) {
}
