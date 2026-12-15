package com.utm.safety.emergency.application;

import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.IncidentPageVm;
import com.utm.safety.emergency.api.viewmodel.incident.RootCauseVm;
import com.utm.safety.emergency.api.viewmodel.stats.EmergencyStatsVm;
import com.utm.safety.emergency.api.viewmodel.stats.EmergencyTrendVm;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.List;

@Service
public class EmergencyIncidentServiceImpl implements EmergencyIncidentService {

    public static final List<IncidentStatus> OPEN_STATUSES = List.of(
            IncidentStatus.ACTIVE,
            IncidentStatus.PENDING_CONFIRMATION,
            IncidentStatus.EXECUTING,
            IncidentStatus.ESCALATED);

    private final EmergencyIncidentLifecycleUseCase lifecycleUseCase;
    private final EmergencyIncidentAnalyticsUseCase analyticsUseCase;

    public EmergencyIncidentServiceImpl(
            EmergencyIncidentLifecycleUseCase lifecycleUseCase,
            EmergencyIncidentAnalyticsUseCase analyticsUseCase) {
        this.lifecycleUseCase = lifecycleUseCase;
        this.analyticsUseCase = analyticsUseCase;
    }

    @Override
    public EmergencyIncidentVm createIncident(EmergencyIncidentPostVm postVm, String reportedBy) {
        return lifecycleUseCase.createIncident(postVm, reportedBy);
    }

    @Override
    public IncidentPageVm searchIncidents(String status, EmergencySeverity severity, EmergencyType type, String droneId,
            ZonedDateTime from, ZonedDateTime to, int limit, int offset) {
        return lifecycleUseCase.searchIncidents(status, severity, type, droneId, from, to, limit, offset);
    }

    @Override
    public List<EmergencyIncidentVm> getActiveIncidents() {
        return lifecycleUseCase.getActiveIncidents();
    }

    @Override
    public EmergencyIncidentVm getIncidentById(String id) {
        return lifecycleUseCase.getIncidentById(id);
    }

    @Override
    public EmergencyIncidentVm resolveIncident(String id, String resolvedBy, String resolutionNotes) {
        return lifecycleUseCase.resolveIncident(id, resolvedBy, resolutionNotes);
    }

    @Override
    public int resolveIncidentsByConflict(String conflictId, String resolutionNotes) {
        return lifecycleUseCase.resolveIncidentsByConflict(conflictId, resolutionNotes);
    }

    @Override
    public EmergencyIncidentVm updateRootCause(String id, RootCauseVm rootCauseVm) {
        return lifecycleUseCase.updateRootCause(id, rootCauseVm);
    }

    @Override
    public EmergencyStatsVm getStats(ZonedDateTime from, ZonedDateTime to) {
        return analyticsUseCase.getStats(from, to);
    }

    @Override
    public List<EmergencyTrendVm> getTrends(ZonedDateTime from, ZonedDateTime to, String interval) {
        return analyticsUseCase.getTrends(from, to, interval);
    }
}
