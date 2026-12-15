package com.utm.safety.emergency.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HubLocationVm(
        String id,
        String code,
        String name,
        @JsonAlias({"lat", "latitude"}) Double latitude,
        @JsonAlias({"lon", "lng", "longitude"}) Double longitude,
        String status,
        Location location,
        Integer maxSimultaneousDrones,
        Integer occupiedDrones,
        Boolean geometryCompliant,
        Boolean emiHazardPresent
) {
    public HubLocationVm(
            String id,
            String code,
            String name,
            Double latitude,
            Double longitude,
            String status
    ) {
        this(id, code, name, latitude, longitude, status, null, null, null, null, null);
    }

    public HubLocationVm(
            String id,
            String code,
            String name,
            Double latitude,
            Double longitude,
            String status,
            Location location
    ) {
        this(id, code, name, latitude, longitude, status, location, null, null, null, null);
    }

    public HubLocationVm(
            String id,
            String code,
            String name,
            Double latitude,
            Double longitude,
            String status,
            Location location,
            Integer maxSimultaneousDrones,
            Integer occupiedDrones
    ) {
        this(id, code, name, latitude, longitude, status, location, maxSimultaneousDrones, occupiedDrones, null, null);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Location(
            @JsonAlias({"lat", "latitude"}) Double latitude,
            @JsonAlias({"lon", "lng", "longitude"}) Double longitude
    ) {
    }

    @Override
    public Double latitude() {
        if (latitude != null) {
            return latitude;
        }
        return location != null ? location.latitude() : null;
    }

    @Override
    public Double longitude() {
        if (longitude != null) {
            return longitude;
        }
        return location != null ? location.longitude() : null;
    }
}
