package com.utm.flightops.fleet.domain.model;

import java.util.Map;

public record IneligibilityReason(
        String code,
        Map<String, Object> params,
        String defaultMessage) {

    public IneligibilityReason(String code, String defaultMessage) {
        this(code, Map.of(), defaultMessage);
    }
}
