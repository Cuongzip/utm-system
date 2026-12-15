package com.utm.registry.airspace.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum AirspaceReason {
    AIR_TRAFFIC("air_traffic"),
    SENSITIVE("sensitive"),
    PRIVACY("privacy"),
    POPULATION("population"),
    NATURE("nature"),
    NOISE("noise"),
    FOREIGN_TERRITORY("foreign_territory"),
    EMERGENCY("emergency"),
    OTHER("other");

    private final String value;

    AirspaceReason(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AirspaceReason fromValue(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        for (AirspaceReason item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        throw new IllegalArgumentException("Unknown AirspaceReason: " + value);
    }
}
