package com.utm.safety.alert.application;

import com.utm.safety.alert.api.viewmodel.alert.AlertAcknowledgePostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertListVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertPostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertResolvePostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertVm;
import com.utm.safety.alert.infrastructure.mapper.AlertMapper;
import com.utm.safety.alert.infrastructure.persistence.repository.AlertRepository;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class AlertServiceImpl implements AlertService {

    private final AlertQueryUseCase queryUseCase;
    private final AlertLifecycleUseCase lifecycleUseCase;

    public AlertServiceImpl(AlertQueryUseCase queryUseCase, AlertLifecycleUseCase lifecycleUseCase) {
        this.queryUseCase = queryUseCase;
        this.lifecycleUseCase = lifecycleUseCase;
    }

    public static AlertServiceImpl createForTest(
            AlertRepository alertRepository,
            AlertMapper alertMapper,
            SimpMessagingTemplate messagingTemplate) {
        AlertNotificationBroadcaster broadcaster = new AlertNotificationBroadcaster(messagingTemplate);
        return new AlertServiceImpl(
                new AlertQueryUseCase(alertRepository, alertMapper),
                new AlertLifecycleUseCase(alertRepository, alertMapper, broadcaster));
    }

    @Override
    public AlertVm createAlert(AlertPostVm postVm) {
        return lifecycleUseCase.createAlert(postVm);
    }

    @Override
    public AlertVm getAlertById(String id) {
        return queryUseCase.getAlertById(id);
    }

    @Override
    public AlertListVm getAlerts(
            String droneId,
            String flightId,
            String severity,
            String status,
            Boolean acknowledged,
            Boolean resolved,
            String alertType,
            int pageNo,
            int pageSize) {
        return queryUseCase.getAlerts(droneId, flightId, severity, status, acknowledged, resolved, alertType, pageNo, pageSize);
    }

    @Override
    public List<AlertVm> getActiveAlerts() {
        return queryUseCase.getActiveAlerts();
    }

    @Override
    public AlertVm acknowledgeAlert(String id, AlertAcknowledgePostVm acknowledgeVm) {
        return lifecycleUseCase.acknowledgeAlert(id, acknowledgeVm);
    }

    @Override
    public AlertVm resolveAlert(String id, AlertResolvePostVm resolveVm) {
        return lifecycleUseCase.resolveAlert(id, resolveVm);
    }

    @Override
    public int resolveByConflictId(String conflictId, String resolutionNotes) {
        return lifecycleUseCase.resolveByConflictId(conflictId, resolutionNotes);
    }

    @Override
    public int resolveByIncidentId(String incidentId, String resolutionNotes) {
        return lifecycleUseCase.resolveByIncidentId(incidentId, resolutionNotes);
    }
}
