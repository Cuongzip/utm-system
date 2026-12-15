package com.utm.safety.emergency.api.viewmodel.incident;

import java.util.List;

public record IncidentPageVm(
        List<EmergencyIncidentVm> data,
        long total,
        int limit,
        int offset
) {
}