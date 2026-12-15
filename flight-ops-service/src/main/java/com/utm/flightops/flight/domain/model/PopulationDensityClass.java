package com.utm.flightops.flight.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum PopulationDensityClass {
    CONTROLLED_GROUND_AREA("controlled_ground_area"),
    SPARSE_UNDER_5("sparse_under_5"),
    RURAL_UNDER_50("rural_under_50"),
    SUBURBAN_UNDER_500("suburban_under_500"),
    URBAN_UNDER_5000("urban_under_5000"),
    DENSE_URBAN_UNDER_50000("dense_urban_under_50000"),
    GATHERING_OVER_50000("gathering_over_50000");

    private final String value;

    PopulationDensityClass(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static PopulationDensityClass fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (PopulationDensityClass densityClass : PopulationDensityClass.values()) {
            if (densityClass.value.equalsIgnoreCase(value) || densityClass.name().equalsIgnoreCase(value)) {
                return densityClass;
            }
        }
        throw new IllegalArgumentException("Unknown PopulationDensityClass: " + value);
    }
}
