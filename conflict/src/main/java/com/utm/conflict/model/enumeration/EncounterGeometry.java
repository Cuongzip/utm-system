package com.utm.conflict.model.enumeration;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum EncounterGeometry {
    HEAD_ON("head_on"),
    CONVERGING("converging"),
    OVERTAKING("overtaking"),
    AIRSPACE_OR_SINGLE("airspace_or_single"),
    UNKNOWN("unknown");

    private final String value;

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
