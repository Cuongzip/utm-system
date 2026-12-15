package com.utm.safety.emergency.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum InterdictionOrderLevel {
    NONE("none"),
    PERMIT_CANCELLATION("permit_cancellation"),
    FLIGHT_SUSPENSION("flight_suspension"),
    FORCED_LANDING("forced_landing");

    private final String value;

    InterdictionOrderLevel(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static InterdictionOrderLevel fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim();
        for (InterdictionOrderLevel level : values()) {
            if (level.value.equalsIgnoreCase(normalized) || level.name().equalsIgnoreCase(normalized)) {
                return level;
            }
        }
        return null;
    }
}
