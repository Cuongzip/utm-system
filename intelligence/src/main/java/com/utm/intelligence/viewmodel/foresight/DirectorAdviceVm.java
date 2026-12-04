package com.utm.intelligence.viewmodel.foresight;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DirectorAdviceVm(
        String summary,
        String cause,
        List<DirectorOptionVm> options,
        int recommendedIndex,
        String source
) {
}
