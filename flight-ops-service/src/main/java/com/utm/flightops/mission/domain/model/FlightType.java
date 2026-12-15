package com.utm.flightops.mission.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum FlightType {
    DELIVERY("delivery"),
    INSPECTION("inspection"),
    SURVEILLANCE("surveillance"),
    TRAINING("training"),
    TEST("test"),
    REPOSITIONING("repositioning"),
    EMERGENCY("emergency"),
    SURVEY("survey");

    private final String value;

    FlightType(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static FlightType fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (FlightType type : FlightType.values()) {
            if (type.value.equalsIgnoreCase(value) || type.name().equalsIgnoreCase(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown FlightType: " + value);
    }
}
