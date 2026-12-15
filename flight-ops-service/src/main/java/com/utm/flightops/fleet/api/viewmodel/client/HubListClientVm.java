package com.utm.flightops.fleet.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HubListClientVm(List<HubClientVm> items, long total) {
}
