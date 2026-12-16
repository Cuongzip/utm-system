package com.utm.safety.emergency.api.viewmodel.protocol;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.ResponseAction;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record EmergencyProtocolPostVm(
        @NotBlank @Size(min = 1, max = 100) String name,
        String description,
        @NotNull EmergencyType emergencyType,
        @NotNull EmergencySeverity severity,
        @NotNull ResponseAction responseAction,
        ResponseAction fallbackAction,
        Boolean requiresConfirmation,
        Integer confirmationTimeoutSeconds,
        Boolean autoExecuteOnTimeout,
        Integer priority,
        Boolean isActive
) {
}
