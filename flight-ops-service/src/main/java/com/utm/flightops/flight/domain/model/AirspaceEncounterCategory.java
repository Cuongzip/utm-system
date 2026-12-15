package com.utm.flightops.flight.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum AirspaceEncounterCategory {
    AEC_1("aec_1", AirRiskClass.ARC_D, true),
    AEC_2("aec_2", AirRiskClass.ARC_D, false),
    AEC_3("aec_3", AirRiskClass.ARC_D, true),
    AEC_4("aec_4", AirRiskClass.ARC_C, false),
    AEC_5("aec_5", AirRiskClass.ARC_C, false),
    AEC_6("aec_6", AirRiskClass.ARC_C, false),
    AEC_7("aec_7", AirRiskClass.ARC_C, true),
    AEC_8("aec_8", AirRiskClass.ARC_C, true),
    AEC_9("aec_9", AirRiskClass.ARC_C, false),
    AEC_10("aec_10", AirRiskClass.ARC_B, false),
    AEC_11("aec_11", AirRiskClass.ARC_B, false),
    AEC_12("aec_12", AirRiskClass.ARC_A, false);

    private final String value;
    private final AirRiskClass initialArc;
    private final boolean controlledAirspace;

    AirspaceEncounterCategory(String value, AirRiskClass initialArc, boolean controlledAirspace) {
        this.value = value;
        this.initialArc = initialArc;
        this.controlledAirspace = controlledAirspace;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    public boolean isVllEligibleForCommonStructureReduction() {
        return this == AEC_7 || this == AEC_8 || this == AEC_9;
    }

    @JsonCreator
    public static AirspaceEncounterCategory fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().replace('-', '_').replace(' ', '_');
        for (AirspaceEncounterCategory category : AirspaceEncounterCategory.values()) {
            if (category.value.equalsIgnoreCase(normalized) || category.name().equalsIgnoreCase(normalized)) {
                return category;
            }
        }
        throw new IllegalArgumentException("Unknown AirspaceEncounterCategory: " + value);
    }
}
