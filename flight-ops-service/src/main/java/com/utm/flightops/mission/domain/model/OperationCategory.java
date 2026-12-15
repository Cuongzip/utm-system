package com.utm.flightops.mission.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum OperationCategory {
    OPEN("open"),
    SPECIFIC("specific"),
    CERTIFIED("certified");

    private final String value;

    OperationCategory(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static OperationCategory fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (OperationCategory category : OperationCategory.values()) {
            if (category.value.equalsIgnoreCase(value) || category.name().equalsIgnoreCase(value)) {
                return category;
            }
        }
        throw new IllegalArgumentException("Unknown OperationCategory: " + value);
    }
}
