package com.utm.emergency.application;

import com.utm.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.emergency.domain.model.ResponseAction;
import com.utm.emergency.infrastructure.persistence.entity.EmergencyIncident;
import org.springframework.stereotype.Service;

@Service
public class ResponseExecutorServiceImpl implements ResponseExecutorService {

    private final EmergencyExecutionUseCase executionUseCase;

    public ResponseExecutorServiceImpl(EmergencyExecutionUseCase executionUseCase) {
        this.executionUseCase = executionUseCase;
    }

    static void runWithPreloadedFlight(FlightSummaryVm flight, Runnable action) {
        EmergencyExecutionUseCase.runWithPreloadedFlight(flight, action);
    }

    @Override
    public ValidationResult validateAction(EmergencyIncident incident, ResponseAction action) {
        return executionUseCase.validateAction(incident, action);
    }

    @Override
    public void executeResponse(EmergencyIncident incident, ResponseAction action, ResponseAction fallbackAction) {
        executionUseCase.executeResponse(incident, action, fallbackAction);
    }

    @Override
    public void recordDelegatedConflictAudit(EmergencyIncident incident, ResponseAction executedAction) {
        executionUseCase.recordDelegatedConflictAudit(incident, executedAction);
    }
}
