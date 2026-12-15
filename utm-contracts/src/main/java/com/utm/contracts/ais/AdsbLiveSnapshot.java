package com.utm.contracts.ais;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdsbLiveSnapshot(
        int count,
        Instant updatedAt,
        List<AdsbAircraftSnapshot> aircraft
) {
    public AdsbLiveSnapshot {
        aircraft = aircraft == null ? List.of() : List.copyOf(aircraft);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AdsbAircraftSnapshot(
            String hex,
            String callsign,
            @JsonAlias("lat") Double latitude,
            @JsonAlias("lon") Double longitude,
            Double altitudeM,
            Double altitudeFt,
            Boolean onGround,
            Double trackDeg,
            Double groundSpeedKt,
            Double verticalRateFpm
    ) {
        public AdsbAircraftSnapshot(
                String hex,
                String callsign,
                Double latitude,
                Double longitude,
                Double altitudeM,
                Double altitudeFt,
                Boolean onGround
        ) {
            this(hex, callsign, latitude, longitude, altitudeM, altitudeFt, onGround, null, null, null);
        }

        public Double effectiveAltitudeM() {
            if (altitudeM != null) {
                return altitudeM;
            }
            return altitudeFt != null ? altitudeFt * 0.3048 : null;
        }
    }
}
