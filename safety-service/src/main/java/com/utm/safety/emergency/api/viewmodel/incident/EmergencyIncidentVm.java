package com.utm.safety.emergency.api.viewmodel.incident;

import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.InterdictionOrderLevel;
import com.utm.safety.emergency.domain.model.OperationalIntentState;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.model.RootCause;
import com.utm.safety.emergency.domain.model.VnAuthorityTier;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

public record EmergencyIncidentVm(
        String id,
        String incidentNumber,
        String droneId,
        String flightId,
        String protocolId,
        EmergencyType emergencyType,
        EmergencySeverity severity,
        IncidentStatus status,
        String message,
        Map<String, Object> detectionData,
        Double latitude,
        Double longitude,
        Double altitude,
        ResponseAction responseAction,
        boolean wasAutoExecuted,
        boolean confirmationRequired,
        String confirmedBy,
        ZonedDateTime confirmedAt,
        ZonedDateTime confirmationTimeoutAt,
        ZonedDateTime actionStartedAt,
        ZonedDateTime actionCompletedAt,
        Boolean actionSuccess,
        String actionError,
        ZonedDateTime resolvedAt,
        String resolvedBy,
        String resolutionNotes,
        RootCause rootCause,
        String rootCauseNotes,
        String lessonsLearned,
        List<IncidentTimelineEventVm> timeline,
        ZonedDateTime detectedAt,
        ZonedDateTime createdOn,
        ZonedDateTime lastModifiedOn,
        OperationalIntentState operationalIntentState,
        ZonedDateTime contingentDeclaredAt,
        ZonedDateTime contingentNotifiedAt,
        String lostC2ProcedureApplied,
        String diversionHubId,
        Boolean diversionAirspaceVerified,
        Double diversionEnergyMarginPct,
        Double groundRiskBufferM,
        Boolean estopSafetyGateTriggered,
        Boolean erpNotified,
        VnAuthorityTier vnAuthorityTier,
        InterdictionOrderLevel interdictionOrderLevel
) {
    public EmergencyIncidentVm(
            String id,
            String incidentNumber,
            String droneId,
            String flightId,
            String protocolId,
            EmergencyType emergencyType,
            EmergencySeverity severity,
            IncidentStatus status,
            String message,
            Map<String, Object> detectionData,
            Double latitude,
            Double longitude,
            Double altitude,
            ResponseAction responseAction,
            boolean wasAutoExecuted,
            boolean confirmationRequired,
            String confirmedBy,
            ZonedDateTime confirmedAt,
            ZonedDateTime confirmationTimeoutAt,
            ZonedDateTime actionStartedAt,
            ZonedDateTime actionCompletedAt,
            Boolean actionSuccess,
            String actionError,
            ZonedDateTime resolvedAt,
            String resolvedBy,
            String resolutionNotes,
            RootCause rootCause,
            String rootCauseNotes,
            String lessonsLearned,
            List<IncidentTimelineEventVm> timeline,
            ZonedDateTime detectedAt,
            ZonedDateTime createdOn,
            ZonedDateTime lastModifiedOn
    ) {
        this(id, incidentNumber, droneId, flightId, protocolId, emergencyType, severity, status,
                message, detectionData, latitude, longitude, altitude, responseAction, wasAutoExecuted,
                confirmationRequired, confirmedBy, confirmedAt, confirmationTimeoutAt, actionStartedAt,
                actionCompletedAt, actionSuccess, actionError, resolvedAt, resolvedBy, resolutionNotes,
                rootCause, rootCauseNotes, lessonsLearned, timeline, detectedAt, createdOn, lastModifiedOn,
                null, null, null, null, null, null, null, null, null, null, null, null);
    }
}
