package com.utm.safety.emergency.api.viewmodel.incident;

import java.util.Map;

public record IncidentTimelineEventVm(
        String timestamp,
        String event,
        Map<String, Object> data
) {
}
