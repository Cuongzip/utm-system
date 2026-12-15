package com.utm.safety.conflict.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum EncounterGeometry {
    HEAD_ON("head_on"),
    CONVERGING("converging"),
    OVERTAKING("overtaking"),
    AIRSPACE_OR_SINGLE("airspace_or_single"),
    UNKNOWN("unknown");

    private final String value;

    EncounterGeometry(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static EncounterGeometry fromValue(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        for (EncounterGeometry geometry : values()) {
            if (geometry.value.equalsIgnoreCase(trimmed) || geometry.name().equalsIgnoreCase(trimmed)) {
                return geometry;
            }
        }
        return null;
    }
}
