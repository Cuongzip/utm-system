package com.utm.emergency.api.viewmodel.incident;

import java.util.List;

public record IncidentPageVm(
        List<EmergencyIncidentVm> data,
        long total,
        int limit,
        int offset
) {
}