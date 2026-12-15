package com.utm.telemetrygw.telemetry.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum OperatorLocationAltitudeType {
    TAKEOFF("takeoff"),
    DYNAMIC("dynamic"),
    FIXED("fixed");

    private final String value;

    OperatorLocationAltitudeType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static OperatorLocationAltitudeType fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        for (OperatorLocationAltitudeType item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        throw new IllegalArgumentException("Unknown OperatorLocationAltitudeType: " + value);
    }
}
