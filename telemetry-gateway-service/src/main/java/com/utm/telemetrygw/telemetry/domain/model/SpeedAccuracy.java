package com.utm.telemetrygw.telemetry.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum SpeedAccuracy {
    SA_UNKNOWN("SAUnknown"),
    SA_10MPS_PLUS("SA10mpsPlus"),
    SA_10MPS("SA10mps"),
    SA_3MPS("SA3mps"),
    SA_1MPS("SA1mps"),
    SA_03MPS("SA03mps");

    private final String value;

    SpeedAccuracy(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static SpeedAccuracy fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        for (SpeedAccuracy item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        throw new IllegalArgumentException("Unknown SpeedAccuracy: " + value);
    }
}
