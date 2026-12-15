package com.utm.emergency.api.viewmodel.incident;

import com.utm.emergency.api.viewmodel.protocol.EmergencyProtocolVm;

import java.time.ZonedDateTime;

public record PendingConfirmationVm(
        String incidentId,
        EmergencyIncidentVm incident,
        EmergencyProtocolVm protocol,
        ZonedDateTime timeoutAt
) {
}