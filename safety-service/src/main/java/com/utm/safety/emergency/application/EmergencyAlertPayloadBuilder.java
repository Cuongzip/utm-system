package com.utm.safety.emergency.application;

import com.utm.safety.alert.api.AlertTriggerCommand;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class EmergencyAlertPayloadBuilder {

    private final EmergencyProtocolMatcher protocolMatcher;

    public EmergencyAlertPayloadBuilder(EmergencyProtocolMatcher protocolMatcher) {
        this.protocolMatcher = protocolMatcher;
    }

    public AlertTriggerCommand buildProtocolAlert(
            EmergencyIncident incident,
            EmergencyProtocol protocol,
            String message,
            String messageKey,
            Map<String, Object> messageParams) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("emergencyType", incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : null);
        details.put("responseAction", protocol.getResponseAction() != null ? protocol.getResponseAction().name() : null);
        details.put("protocolId", protocol.getId());
        attachMessageMetadata(details, messageKey, messageParams);
        return new AlertTriggerCommand(
                protocolMatcher.mapEmergencyTypeToAlertType(incident.getEmergencyType()),
                protocolMatcher.mapToAlertSeverity(incident.getSeverity()),
                incident.getFlightId(),
                incident.getDroneId(),
                null,
                null,
                incident.getId(),
                message,
                details);
    }

    public AlertTriggerCommand buildFallbackAlert(
            EmergencyIncident incident,
            String message,
            String messageKey,
            Map<String, Object> messageParams) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("emergencyType", incident.getEmergencyType() != null ? incident.getEmergencyType().getValue() : null);
        details.put("responseAction", ResponseAction.LAND.name());
        attachMessageMetadata(details, messageKey, messageParams);
        return new AlertTriggerCommand(
                protocolMatcher.mapEmergencyTypeToAlertType(incident.getEmergencyType()),
                protocolMatcher.mapToAlertSeverity(incident.getSeverity()),
                incident.getFlightId(),
                incident.getDroneId(),
                null,
                null,
                incident.getId(),
                message,
                details);
    }

    public Map<String, Object> buildAutoFailsafeAlertParams(EmergencyIncident incident, String actionName) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("action", actionName);
        params.put("incidentMessage", incident.getMessage() != null ? incident.getMessage() : "");
        Map<String, Object> detectionData = incident.getDetectionData();
        if (detectionData != null && detectionData.get("messageKey") instanceof String incKey && !incKey.isBlank()) {
            params.put("incidentMessageKey", incKey);
            Object incParams = detectionData.get("messageParams");
            if (incParams instanceof Map<?, ?>) {
                params.put("incidentMessageParams", incParams);
            }
        }
        return params;
    }

    private static void attachMessageMetadata(
            Map<String, Object> details, String messageKey, Map<String, Object> messageParams) {
        if (details == null || messageKey == null || messageKey.isBlank()) {
            return;
        }
        details.put("messageKey", messageKey);
        details.put("messageParams", messageParams != null ? new LinkedHashMap<>(messageParams) : Map.of());
    }
}
