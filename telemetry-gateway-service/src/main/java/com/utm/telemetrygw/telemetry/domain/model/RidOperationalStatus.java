package com.utm.telemetrygw.telemetry.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum RidOperationalStatus {
    UNDECLARED("undeclared"),
    GROUND("ground"),
    AIRBORNE("airborne"),
    EMERGENCY("emergency"),
    REMOTE_ID_SYSTEM_FAILURE("remote_id_system_failure");

    private final String value;

    RidOperationalStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static RidOperationalStatus fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        for (RidOperationalStatus item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        if ("RemoteIDSystemFailure".equalsIgnoreCase(normalized)) {
            return REMOTE_ID_SYSTEM_FAILURE;
        }
        throw new IllegalArgumentException("Unknown RidOperationalStatus: " + value);
    }
}
