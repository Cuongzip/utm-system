package com.utm.contracts.ais;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MetarFeedSnapshot(
        int count,
        Instant updatedAt,
        List<MetarStationSnapshot> reports
) {
    public MetarFeedSnapshot {
        reports = reports == null ? List.of() : List.copyOf(reports);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MetarStationSnapshot(
            String icaoId,
            String stationName,
            Double latitude,
            Double longitude,
            Double windSpeedMs,
            Double windGustMs,
            Integer windDirectionDeg,
            String flightCategory
    ) {
    }
}
