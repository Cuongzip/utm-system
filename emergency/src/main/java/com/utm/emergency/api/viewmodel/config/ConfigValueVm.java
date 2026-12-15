package com.utm.emergency.api.viewmodel.config;

import jakarta.validation.constraints.NotNull;

public record ConfigValueVm(
        @NotNull Object value,
        String description
) {
}