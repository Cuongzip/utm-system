package com.utm.simulation.simulation.domain.model;

import java.util.Map;

public record PendingEvent(
        String sessionId,
        String eventType,
        String scenario,
        String message,
        String severity,
        Map<String, Object> configJson
) {
}
