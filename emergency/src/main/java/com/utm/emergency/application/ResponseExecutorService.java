package com.utm.emergency.application;

import com.utm.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.emergency.domain.model.ResponseAction;

public interface ResponseExecutorService {
    record ValidationResult(boolean safe, String reason, ResponseAction recommendedAction) {}
    ValidationResult validateAction(EmergencyIncident incident, ResponseAction action);
    void executeResponse(EmergencyIncident incident, ResponseAction action, ResponseAction fallbackAction);
    default void recordDelegatedConflictAudit(EmergencyIncident incident, ResponseAction executedAction) {}
}