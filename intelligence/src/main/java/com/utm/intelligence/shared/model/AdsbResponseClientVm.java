package com.utm.intelligence.shared.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AdsbResponseClientVm(
        List<AdsbAircraftClientVm> aircraft,
        @JsonAlias("count") Integer total
) {
}
