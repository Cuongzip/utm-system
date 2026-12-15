package com.utm.safety.conflict.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum ResolutionStrategy {
    HOVER("hover"),
    REROUTE("reroute"),
    DIVERT_ALTITUDE("divert_altitude"),
    RETURN_TO_BASE("return_to_base"),
    SPEED_ADJUSTMENT("speed_adjustment"),
    ALTITUDE_CHANGE("altitude_change"),
    HOLD("hold"),
    AUTO_CLEARED("auto_cleared");

    private final String value;

    ResolutionStrategy(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ResolutionStrategy fromValue(String value) {
        if (value == null) {
            return null;
        }
        for (ResolutionStrategy strategy : values()) {
            if (strategy.value.equalsIgnoreCase(value) || strategy.name().equalsIgnoreCase(value)) {
                return strategy;
            }
        }
        return null;
    }
}
