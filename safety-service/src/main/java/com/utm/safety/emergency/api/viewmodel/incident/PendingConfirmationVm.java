package com.utm.safety.emergency.api.viewmodel.incident;

import com.utm.safety.emergency.api.viewmodel.protocol.EmergencyProtocolVm;

import java.time.ZonedDateTime;

public record PendingConfirmationVm(
        String incidentId,
        EmergencyIncidentVm incident,
        EmergencyProtocolVm protocol,
        ZonedDateTime timeoutAt
) {
}