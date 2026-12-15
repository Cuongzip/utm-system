package com.utm.flightops.flight.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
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
    public static OperationalIntentState fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (OperationalIntentState state : OperationalIntentState.values()) {
            if (state.value.equalsIgnoreCase(value) || state.name().equalsIgnoreCase(value)) {
                return state;
            }
        }
        throw new IllegalArgumentException("Unknown OperationalIntentState: " + value);
    }
}
