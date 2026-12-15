package com.utm.telemetrygw.telemetry.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum VerticalAccuracy {
    VA_UNKNOWN("VAUnknown"),
    VA_150M_PLUS("VA150mPlus"),
    VA_150M("VA150m"),
    VA_45M("VA45m"),
    VA_25M("VA25m"),
    VA_10M("VA10m"),
    VA_3M("VA3m"),
    VA_1M("VA1m");

    private final String value;

    VerticalAccuracy(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static VerticalAccuracy fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        for (VerticalAccuracy item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        throw new IllegalArgumentException("Unknown VerticalAccuracy: " + value);
    }
}
