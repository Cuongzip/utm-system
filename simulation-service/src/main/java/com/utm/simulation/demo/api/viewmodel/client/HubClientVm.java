package com.utm.simulation.demo.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HubClientVm(
        String id,
        String code,
        String name,
        String status,
        Double latitude,
        Double longitude,
        HubLocationClientVm location
) {
    public HubClientVm(String id, String code, String name, String status, Double latitude, Double longitude) {
        this(id, code, name, status, latitude, longitude, null);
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
