package com.utm.flightops.fleet.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HubClientVm(
        String id,
        String code,
        String name,
        String status,
        Double latitude,
        Double longitude,
        @JsonAlias("maxSimultaneousDrones") Integer maxDroneCapacity,
        HubLocationClientVm location
) {
    public HubClientVm(String id, String code, String name, String status,
            Double latitude, Double longitude, Integer maxDroneCapacity) {
        this(id, code, name, status, latitude, longitude, maxDroneCapacity, null);
    }

    @Override
    public Double latitude() {
        return latitude != null ? latitude : (location != null ? location.latitude() : null);
    }

    @Override
    public Double longitude() {
        return longitude != null ? longitude : (location != null ? location.longitude() : null);
    }
}
