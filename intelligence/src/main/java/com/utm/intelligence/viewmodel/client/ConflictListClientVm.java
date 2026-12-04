package com.utm.intelligence.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ConflictListClientVm(List<ConflictClientVm> items, long total) {
}
