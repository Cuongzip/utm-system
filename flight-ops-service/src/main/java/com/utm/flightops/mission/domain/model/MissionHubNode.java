package com.utm.flightops.mission.domain.model;

public record MissionHubNode(
        String id,
        String code,
        String name,
        Double latitude,
        Double longitude,
        String status,
        Integer maxConcurrentFlights
) {

    public boolean isActive() {
        return status == null || "active".equalsIgnoreCase(status.trim());
    }
}
