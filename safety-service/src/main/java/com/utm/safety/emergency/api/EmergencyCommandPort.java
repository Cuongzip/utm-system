package com.utm.safety.emergency.api;

public interface EmergencyCommandPort {

    void reportCollisionIncident(CollisionIncidentCommand command);

    int resolveIncidentsByConflict(String conflictId, String resolutionNotes);
}
