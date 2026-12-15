package com.utm.emergency.application;

import com.utm.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import com.utm.emergency.domain.model.EmergencySeverity;
import com.utm.emergency.domain.model.EmergencyType;
import com.utm.emergency.domain.model.OperationMode;
import com.utm.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.emergency.api.viewmodel.incident.PendingConfirmationVm;

import java.util.List;

public interface DecisionEngineService {
    OperationMode getMode();

    void setMode(OperationMode mode);

    List<PendingConfirmationVm> getPendingConfirmations();

    EmergencyIncidentVm confirmAction(String incidentId, boolean approved, String userId);

    void cancelPendingConfirmation(String incidentId);

    EmergencyProtocol findMatchingProtocol(EmergencyType type, EmergencySeverity severity);

    void processEmergency(EmergencyIncident incident);

    List<EmergencyIncident> prioritizeEmergencies(List<EmergencyIncident> incidents);

    void reloadProtocols();
}
