package com.utm.emergency.infrastructure.client;

import com.utm.emergency.api.viewmodel.client.AlertPostVm;

public interface AlertClientService {
    void publishAlert(AlertPostVm alertPostVm);

    void resolveAlertsByIncident(String incidentId, String resolutionNotes);
}
