package com.utm.registry.airspace.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum AirspaceRestriction {
    PROHIBITED("prohibited"),
    REQ_AUTHORISATION("req_authorisation"),
    CONDITIONAL("conditional"),
    NO_RESTRICTION("no_restriction");

    private final String value;

    AirspaceRestriction(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AirspaceRestriction fromValue(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        for (AirspaceRestriction item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        if ("req_authorization".equalsIgnoreCase(normalized) || "REQ_AUTHORIZATION".equalsIgnoreCase(normalized)) {
            return REQ_AUTHORISATION;
        }
        throw new IllegalArgumentException("Unknown AirspaceRestriction: " + value);
    }
}
