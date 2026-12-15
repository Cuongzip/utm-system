package com.utm.safety.foresight.api.viewmodel;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record LatLonVm(double lat, double lon) {
}
