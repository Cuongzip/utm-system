package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.EmergencyReportPostVm;

public interface ConflictEmergencyClient {

    void reportCollisionIncident(EmergencyReportPostVm payload, String conflictId, String executedAction);

    void autoResolveByConflict(String conflictId, String resolutionNotes);
}
