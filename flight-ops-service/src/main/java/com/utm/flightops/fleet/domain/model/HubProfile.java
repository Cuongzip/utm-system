package com.utm.flightops.fleet.domain.model;

public record HubProfile(
        String id,
        String name,
        String status,
        Double latitude,
        Double longitude,
        Integer maxDroneCapacity) {

    public boolean isActive() {
        return status == null || !"inactive".equalsIgnoreCase(status.trim());
    }
}
