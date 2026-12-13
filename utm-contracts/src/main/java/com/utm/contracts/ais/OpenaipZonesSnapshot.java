package com.utm.contracts.ais;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record OpenaipZonesSnapshot(
        int count,
        boolean enabled,
        String country,
        Instant updatedAt,
        List<OpenaipZoneSnapshot> airspaces
) {
    public OpenaipZonesSnapshot {
        airspaces = airspaces == null ? List.of() : List.copyOf(airspaces);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OpenaipZoneSnapshot(
            String id,
            String name,
            String type,
            String severity,
            Double lowerLimitM,
            Double upperLimitM,
            Map<String, Object> geometry
    ) {
    }
}
