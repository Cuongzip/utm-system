package com.utm.safety.emergency.application;

import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.PendingConfirmationVm;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.OperationMode;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class DecisionEngineServiceImpl implements DecisionEngineService {

    private final EmergencyDecisionUseCase decisionUseCase;
    private final PendingConfirmationUseCase pendingConfirmationUseCase;

    public DecisionEngineServiceImpl(
            EmergencyDecisionUseCase decisionUseCase,
            PendingConfirmationUseCase pendingConfirmationUseCase) {
        this.decisionUseCase = decisionUseCase;
        this.pendingConfirmationUseCase = pendingConfirmationUseCase;
    }

    @Override
    public OperationMode getMode() {
        return decisionUseCase.getMode();
    }

    @Override
    public void setMode(OperationMode mode) {
        decisionUseCase.setMode(mode);
    }

    @Override
    public List<PendingConfirmationVm> getPendingConfirmations() {
        return decisionUseCase.getPendingConfirmations();
    }

    @Override
    public EmergencyIncidentVm confirmAction(String incidentId, boolean approved, String userId) {
        return decisionUseCase.confirmAction(incidentId, approved, userId);
    }

    @Override
    public void cancelPendingConfirmation(String incidentId) {
        decisionUseCase.cancelPendingConfirmation(incidentId);
    }

    @Override
    public EmergencyProtocol findMatchingProtocol(EmergencyType type, EmergencySeverity severity) {
        return decisionUseCase.findMatchingProtocol(type, severity);
    }

    @Override
    public void processEmergency(EmergencyIncident incident) {
        decisionUseCase.processEmergency(incident);
    }

    @Override
    public List<EmergencyIncident> prioritizeEmergencies(List<EmergencyIncident> incidents) {
        return decisionUseCase.prioritizeEmergencies(incidents);
    }

    @Override
    public void reloadProtocols() {
        decisionUseCase.reloadProtocols();
    }

    public void handleTimeout(String incidentId) {
        decisionUseCase.handleTimeout(incidentId);
    }

    public void destroy() {
        pendingConfirmationUseCase.destroy();
    }
}
