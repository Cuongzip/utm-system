package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.AlertTriggerPostVm;

public interface ConflictAlertClient {

    void triggerAlert(AlertTriggerPostVm payload);

    void autoResolveByConflict(String conflictId, String resolutionNotes);
}
