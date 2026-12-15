package com.utm.safety.emergency.application;

import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.IncidentPageVm;
import com.utm.safety.emergency.api.viewmodel.incident.RootCauseVm;
import com.utm.safety.emergency.api.viewmodel.stats.EmergencyStatsVm;
import com.utm.safety.emergency.api.viewmodel.stats.EmergencyTrendVm;

import java.time.ZonedDateTime;
import java.util.List;

public interface EmergencyIncidentService {
    EmergencyIncidentVm createIncident(EmergencyIncidentPostVm postVm, String reportedBy);

    IncidentPageVm searchIncidents(String status, EmergencySeverity severity, EmergencyType type, String droneId,
            ZonedDateTime from, ZonedDateTime to, int limit, int offset);

    List<EmergencyIncidentVm> getActiveIncidents();

    EmergencyIncidentVm getIncidentById(String id);

    EmergencyIncidentVm resolveIncident(String id, String resolvedBy, String resolutionNotes);

    default int resolveIncidentsByConflict(String conflictId, String resolutionNotes) {
        return 0;
    }

    EmergencyIncidentVm updateRootCause(String id, RootCauseVm rootCauseVm);

    EmergencyStatsVm getStats(ZonedDateTime from, ZonedDateTime to);

    List<EmergencyTrendVm> getTrends(ZonedDateTime from, ZonedDateTime to, String interval);
}
