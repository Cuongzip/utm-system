package com.utm.emergency.api.viewmodel.config;

import com.utm.emergency.domain.model.OperationMode;

import java.util.Map;

public record EmergencySystemConfigVm(
        OperationMode mode,
        Map<String, Object> configs
) {
}