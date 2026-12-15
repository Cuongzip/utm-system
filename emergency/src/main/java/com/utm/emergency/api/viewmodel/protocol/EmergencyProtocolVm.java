package com.utm.emergency.api.viewmodel.protocol;

import com.utm.emergency.domain.model.EmergencySeverity;
import com.utm.emergency.domain.model.EmergencyType;
import com.utm.emergency.domain.model.ResponseAction;

import java.time.ZonedDateTime;

public record EmergencyProtocolVm(
        String id,
        String name,
        String description,
        EmergencyType emergencyType,
        EmergencySeverity severity,
        ResponseAction responseAction,
        ResponseAction fallbackAction,
        boolean requiresConfirmation,
        int confirmationTimeoutSeconds,
        boolean autoExecuteOnTimeout,
        int priority,
        boolean isActive,
        boolean isSystemDefault,
        ZonedDateTime createdOn,
        ZonedDateTime lastModifiedOn
) {
}
