package com.utm.telemetrygw.telemetry.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum HorizontalAccuracy {
    HA_UNKNOWN("HAUnknown"),
    HA_10NM_PLUS("HA10NMPlus"),
    HA_10NM("HA10NM"),
    HA_4NM("HA4NM"),
    HA_2NM("HA2NM"),
    HA_1NM("HA1NM"),
    HA_05NM("HA05NM"),
    HA_03NM("HA03NM"),
    HA_01NM("HA01NM"),
    HA_005NM("HA005NM"),
    HA_30M("HA30m"),
    HA_10M("HA10m"),
    HA_3M("HA3m"),
    HA_1M("HA1m");

    private final String value;

    HorizontalAccuracy(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static HorizontalAccuracy fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        for (HorizontalAccuracy item : values()) {
            if (item.value.equalsIgnoreCase(normalized) || item.name().equalsIgnoreCase(normalized)) {
                return item;
            }
        }
        throw new IllegalArgumentException("Unknown HorizontalAccuracy: " + value);
    }
}
