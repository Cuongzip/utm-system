package com.utm.intelligence.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SimulationSessionListClientVm(
        List<SimulationSessionClientVm> items,
        long total
) {
}
