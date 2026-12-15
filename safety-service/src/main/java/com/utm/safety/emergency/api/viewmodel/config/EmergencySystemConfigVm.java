package com.utm.safety.emergency.api.viewmodel.config;

import com.utm.safety.emergency.domain.model.OperationMode;

import java.util.Map;

public record EmergencySystemConfigVm(
        OperationMode mode,
        Map<String, Object> configs
) {
}