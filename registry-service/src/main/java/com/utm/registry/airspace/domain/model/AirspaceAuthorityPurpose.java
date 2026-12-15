package com.utm.registry.airspace.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum AirspaceAuthorityPurpose {
    AUTHORIZATION("authorization"),
    NOTIFICATION("notification"),
    INFORMATION("information");

    private final String value;

    AirspaceAuthorityPurpose(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AirspaceAuthorityPurpose fromValue(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim();
        for (AirspaceAuthorityPurpose item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        if ("authorisation".equalsIgnoreCase(normalized) || "AUTHORISATION".equalsIgnoreCase(normalized)) {
            return AUTHORIZATION;
        }
        throw new IllegalArgumentException("Unknown AirspaceAuthorityPurpose: " + value);
    }
}
