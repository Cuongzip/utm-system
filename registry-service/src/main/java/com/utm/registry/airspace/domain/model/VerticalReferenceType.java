package com.utm.registry.airspace.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum VerticalReferenceType {
    AGL("AGL"),
    AMSL("AMSL");

    private final String value;

    VerticalReferenceType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static VerticalReferenceType fromValue(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        for (VerticalReferenceType item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        if ("MSL".equalsIgnoreCase(normalized)) {
            return AMSL;
        }
        throw new IllegalArgumentException("Unknown VerticalReferenceType: " + value);
    }
}
