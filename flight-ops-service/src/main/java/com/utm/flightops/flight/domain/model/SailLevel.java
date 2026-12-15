package com.utm.flightops.flight.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Getter;

@Getter
public enum SailLevel {
    SAIL_I("sail_i", 1, RiskAssessmentLevel.LOW),
    SAIL_II("sail_ii", 2, RiskAssessmentLevel.LOW),
    SAIL_III("sail_iii", 3, RiskAssessmentLevel.MEDIUM),
    SAIL_IV("sail_iv", 4, RiskAssessmentLevel.MEDIUM),
    SAIL_V("sail_v", 5, RiskAssessmentLevel.HIGH),
    SAIL_VI("sail_vi", 6, RiskAssessmentLevel.HIGH),
    CERTIFIED("certified", 7, RiskAssessmentLevel.HIGH);

    private final String value;
    private final int levelOrder;
    private final RiskAssessmentLevel summaryRiskLevel;

    SailLevel(String value, int levelOrder, RiskAssessmentLevel summaryRiskLevel) {
        this.value = value;
        this.levelOrder = levelOrder;
        this.summaryRiskLevel = summaryRiskLevel;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static SailLevel fromValue(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim().replace('-', '_').replace(' ', '_');
        for (SailLevel level : SailLevel.values()) {
            if (level.value.equalsIgnoreCase(normalized) || level.name().equalsIgnoreCase(normalized)) {
                return level;
            }
        }
        throw new IllegalArgumentException("Unknown SailLevel: " + value);
    }
}
