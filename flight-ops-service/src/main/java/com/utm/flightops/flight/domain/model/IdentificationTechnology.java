package com.utm.flightops.flight.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum IdentificationTechnology {
    NETWORK_REMOTE_ID("network_remote_id"),
    DIRECT_REMOTE_ID("direct_remote_id"),
    DUAL_REMOTE_ID("dual_remote_id"),
    NONE("none");

    private final String value;

    IdentificationTechnology(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static IdentificationTechnology fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (IdentificationTechnology tech : IdentificationTechnology.values()) {
            if (tech.value.equalsIgnoreCase(value) || tech.name().equalsIgnoreCase(value)) {
                return tech;
            }
        }
        throw new IllegalArgumentException("Unknown IdentificationTechnology: " + value);
    }
}
