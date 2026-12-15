package com.utm.safety.alert.api;

public interface AlertCommandPort {

    void triggerAlert(AlertTriggerCommand command);

    int resolveByConflictId(String conflictId, String resolutionNotes);

    int resolveByIncidentId(String incidentId, String resolutionNotes);
}
