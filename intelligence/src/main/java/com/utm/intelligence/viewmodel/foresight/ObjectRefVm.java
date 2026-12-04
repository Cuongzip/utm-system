package com.utm.intelligence.viewmodel.foresight;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ObjectRefVm(String id, String label) {
}
