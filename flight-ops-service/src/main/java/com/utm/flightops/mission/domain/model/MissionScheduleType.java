package com.utm.flightops.mission.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum MissionScheduleType {
    IMMEDIATE("immediate"),
    MANUAL("manual"),
    SCHEDULED("scheduled"),
    RECURRING("recurring"),
    EVENT_TRIGGERED("event_triggered");

    private final String value;

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static MissionScheduleType fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (MissionScheduleType type : values()) {
            if (type.value.equalsIgnoreCase(value) || type.name().equalsIgnoreCase(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown MissionScheduleType: " + value);
    }
}
