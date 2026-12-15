package com.utm.flightops.mission.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum VisualLineOfSightMode {
    VLOS("vlos"),
    EVLOS("evlos"),
    BVLOS("bvlos");

    private final String value;

    VisualLineOfSightMode(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static VisualLineOfSightMode fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (VisualLineOfSightMode mode : VisualLineOfSightMode.values()) {
            if (mode.value.equalsIgnoreCase(value) || mode.name().equalsIgnoreCase(value)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Unknown VisualLineOfSightMode: " + value);
    }
}
