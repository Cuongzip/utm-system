package com.utm.flightops.mission.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum LostC2LinkProcedure {
    RETURN_TO_HOME("return_to_home"),
    HOVER_AND_WAIT("hover_and_wait"),
    LAND_IMMEDIATELY("land_immediately"),
    CONTINUE_MISSION("continue_mission"),
    DIVERT_TO_ALTERNATE("divert_to_alternate");

    private final String value;

    LostC2LinkProcedure(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static LostC2LinkProcedure fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        for (LostC2LinkProcedure procedure : LostC2LinkProcedure.values()) {
            if (procedure.value.equalsIgnoreCase(value) || procedure.name().equalsIgnoreCase(value)) {
                return procedure;
            }
        }
        throw new IllegalArgumentException("Unknown LostC2LinkProcedure: " + value);
    }
}
