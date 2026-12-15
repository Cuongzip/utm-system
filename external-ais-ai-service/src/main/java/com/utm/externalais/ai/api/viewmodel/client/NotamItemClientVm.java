package com.utm.externalais.ai.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NotamItemClientVm(
        String id,
        String fir,
        @JsonAlias("icao") String icaoLocation,
        String subject,
        @JsonAlias("severity") String significance,
        String scope,
        String text,
        Double latitude,
        Double longitude,
        Double radiusNm,
        Integer lowerFt,
        Integer upperFt,
        Double lowerLimitM,
        Double upperLimitM,
        @JsonAlias("validFrom") String effectiveStart,
        @JsonAlias("validTo") String effectiveEnd,
        Boolean permanent
) {
    public NotamItemClientVm(
            String id, String fir, String icaoLocation, String subject, String significance,
            String scope, String text, Double latitude, Double longitude, Double radiusNm,
            Integer lowerFt, Integer upperFt, String effectiveStart, String effectiveEnd, Boolean permanent) {
        this(id, fir, icaoLocation, subject, significance, scope, text, latitude, longitude, radiusNm,
                lowerFt, upperFt, null, null, effectiveStart, effectiveEnd, permanent);
    }

    public Integer effectiveLowerFt() {
        if (lowerFt != null) {
            return lowerFt;
        }
        return lowerLimitM != null ? (int) Math.round(lowerLimitM * 3.28084) : null;
    }
}
