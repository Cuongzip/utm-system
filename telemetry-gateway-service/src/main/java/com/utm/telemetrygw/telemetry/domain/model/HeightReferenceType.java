package com.utm.telemetrygw.telemetry.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum HeightReferenceType {
    TAKEOFF_LOCATION("takeoff_location"),
    GROUND_LEVEL("ground_level");

    private final String value;

    HeightReferenceType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static HeightReferenceType fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        for (HeightReferenceType item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        if ("TakeoffLocation".equalsIgnoreCase(normalized)) {
            return TAKEOFF_LOCATION;
        }
        if ("GroundLevel".equalsIgnoreCase(normalized)) {
            return GROUND_LEVEL;
        }
        throw new IllegalArgumentException("Unknown HeightReferenceType: " + value);
    }
}
