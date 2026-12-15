package com.utm.safety.conflict.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum ConflictSeverity {
    EMERGENCY("emergency"),
    CRITICAL("critical"),
    HIGH("high"),
    WARNING("warning"),
    MEDIUM("medium"),
    LOW("low");

    private final String value;

    ConflictSeverity(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ConflictSeverity fromValue(String value) {
        if (value == null) {
            return null;
        }
        for (ConflictSeverity severity : values()) {
            if (severity.value.equalsIgnoreCase(value) || severity.name().equalsIgnoreCase(value)) {
                return severity;
            }
        }
        return null;
    }
}
