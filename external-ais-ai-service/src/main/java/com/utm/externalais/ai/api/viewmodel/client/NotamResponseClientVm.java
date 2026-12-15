package com.utm.externalais.ai.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record NotamResponseClientVm(
        @JsonAlias("notams") List<NotamItemClientVm> items,
        @JsonAlias("count") Integer total
) {
}
