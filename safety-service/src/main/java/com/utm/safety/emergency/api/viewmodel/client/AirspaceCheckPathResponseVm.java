package com.utm.safety.emergency.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AirspaceCheckPathResponseVm(
        boolean safe,
        List<Object> violations
) {
}
