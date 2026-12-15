package com.utm.emergency.api.viewmodel.config;

import com.utm.emergency.domain.model.OperationMode;
import jakarta.validation.constraints.NotNull;

public record OperationModeVm(
        @NotNull OperationMode mode
) {
}