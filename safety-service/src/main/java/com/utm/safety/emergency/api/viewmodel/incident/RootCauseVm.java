package com.utm.safety.emergency.api.viewmodel.incident;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.safety.emergency.domain.model.RootCause;
import jakarta.validation.constraints.NotNull;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RootCauseVm(
        @NotNull RootCause rootCause,
        @JsonAlias("rootCauseNotes") String notes,
        String lessonsLearned
) {
}
