package com.utm.safety.emergency.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum OperationalIntentState {
    PLANNED("planned"),
    ACCEPTED("accepted"),
    ACTIVATED("activated"),
    NONCONFORMING("nonconforming"),
    CONTINGENT("contingent"),
    ENDED("ended");

    private final String value;

    OperationalIntentState(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static OperationalIntentState fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim();
        for (OperationalIntentState state : values()) {
            if (state.value.equalsIgnoreCase(normalized) || state.name().equalsIgnoreCase(normalized)) {
                return state;
            }
        }
        return null;
    }
}
