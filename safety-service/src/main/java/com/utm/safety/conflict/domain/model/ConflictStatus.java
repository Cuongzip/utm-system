package com.utm.safety.conflict.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum ConflictStatus {
    DETECTED("detected"),
    NOTIFIED("notified"),
    ACKNOWLEDGED("acknowledged"),
    RESOLVING("resolving"),
    RESOLVED("resolved"),
    DISMISSED("dismissed");

    private final String value;

    ConflictStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ConflictStatus fromValue(String value) {
        if (value == null) {
            return null;
        }
        for (ConflictStatus status : values()) {
            if (status.value.equalsIgnoreCase(value) || status.name().equalsIgnoreCase(value)) {
                return status;
            }
        }
        return null;
    }
}
