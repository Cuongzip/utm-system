package com.utm.safety.emergency.application;

import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.domain.model.ResponseAction;

public interface ResponseExecutorService {
    record ValidationResult(boolean safe, String reason, ResponseAction recommendedAction) {}
    ValidationResult validateAction(EmergencyIncident incident, ResponseAction action);
    void executeResponse(EmergencyIncident incident, ResponseAction action, ResponseAction fallbackAction);
    default void recordDelegatedConflictAudit(EmergencyIncident incident, ResponseAction executedAction) {}
}