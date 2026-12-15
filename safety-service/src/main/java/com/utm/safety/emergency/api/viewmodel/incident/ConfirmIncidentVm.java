package com.utm.safety.emergency.api.viewmodel.incident;

import jakarta.validation.constraints.NotNull;

public record ConfirmIncidentVm(
        @NotNull Boolean approved
) {
}