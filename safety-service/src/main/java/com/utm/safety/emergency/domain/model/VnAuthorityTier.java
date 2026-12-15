package com.utm.safety.emergency.domain.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum VnAuthorityTier {
    CUC_TAC_CHIEN("cuc_tac_chien"),
    BO_TU_LENH_QUAN_KHU("bo_tu_lenh_quan_khu"),
    BO_CHQS_TINH("bo_chqs_tinh"),
    URGENT_RESCUE_EXEMPT("urgent_rescue_exempt");

    private final String value;

    VnAuthorityTier(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static VnAuthorityTier fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String normalized = raw.trim();
        for (VnAuthorityTier tier : values()) {
            if (tier.value.equalsIgnoreCase(normalized) || tier.name().equalsIgnoreCase(normalized)) {
                return tier;
            }
        }
        return null;
    }
}
