package com.utm.flightops.flight.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum FlightStatus {
    PLANNED("planned"),
    SCHEDULED("scheduled"),
    AUTHORIZED("authorized"),
    ACTIVE("active"),
    COMPLETED("completed"),
    CANCELLED("cancelled"),
    DIVERTED("diverted"),
    EMERGENCY_LANDING("emergency_landing");

    private final String value;

    FlightStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static FlightStatus fromValue(String value) {
        if (value == null) {
            return null;
        }
        for (FlightStatus status : FlightStatus.values()) {
            if (status.value.equalsIgnoreCase(value) || status.name().equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown FlightStatus: " + value);
    }
}
