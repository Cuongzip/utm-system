package com.utm.fleet.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MissionListClientVm(List<MissionClientVm> items, long total) {
}
