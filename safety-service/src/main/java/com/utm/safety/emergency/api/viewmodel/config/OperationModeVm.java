package com.utm.safety.emergency.api.viewmodel.config;

import com.utm.safety.emergency.domain.model.OperationMode;
import jakarta.validation.constraints.NotNull;

public record OperationModeVm(
        @NotNull OperationMode mode
) {
}