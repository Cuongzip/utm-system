package com.utm.registry.airspace.domain.model;

import java.util.List;

public record GeoJsonPolygon(
        String type,
        List<List<List<Double>>> coordinates
) {
}
