package com.utm.intelligence.shared.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;
import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AirspaceCheckPathClientVm(
        boolean safe,
        List<Map<String, Object>> violations
) {
}
