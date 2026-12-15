package com.utm.externalais.ai.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MetarReportClientVm(
        String icaoId,
        Double latitude,
        Double longitude,
        Double windSpeedMs,
        Double windGustMs
) {
}
