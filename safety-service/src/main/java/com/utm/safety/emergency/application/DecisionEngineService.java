package com.utm.safety.emergency.application;

import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.OperationMode;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.PendingConfirmationVm;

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
