package com.utm.flightops.flight.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum AirRiskClass {
    ARC_A("arc_a"),
    ARC_B("arc_b"),
    ARC_C("arc_c"),
    ARC_D("arc_d");

    private final String value;

    AirRiskClass(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static AirRiskClass fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().replace('-', '_');
        for (AirRiskClass arc : AirRiskClass.values()) {
            if (arc.value.equalsIgnoreCase(normalized) || arc.name().equalsIgnoreCase(normalized)) {
                return arc;
            }
        }
        throw new IllegalArgumentException("Unknown AirRiskClass: " + value);
    }
}
