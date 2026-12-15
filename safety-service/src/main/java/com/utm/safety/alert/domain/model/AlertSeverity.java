package com.utm.safety.alert.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;

public enum AlertSeverity {
    LOW("LOW"),
    MEDIUM("MEDIUM"),
    HIGH("HIGH"),
    CRITICAL("CRITICAL");

    private final String value;

    AlertSeverity(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AlertSeverity fromValue(String value) {
        if (value == null || value.isBlank()) {
            return MEDIUM;
        }
        String normalized = value.trim();
        if ("EMERGENCY".equalsIgnoreCase(normalized)) {
            return CRITICAL;
        }
        if ("WARNING".equalsIgnoreCase(normalized)) {
            return MEDIUM;
        }
        for (AlertSeverity severity : values()) {
            if (severity.value.equalsIgnoreCase(normalized)) {
                return severity;
            }
        }
        throw new BadRequestException(MessageCode.INVALID_ALERT_SEVERITY, "severity", value);
    }
}
