package com.utm.starter.outbox;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@FunctionalInterface
public interface OutboxEventSender {

    void send(OutboxEvent event);

    default Map<String, String> sendBatch(List<OutboxEvent> events) {
        if (events == null || events.isEmpty()) {
            return Map.of();
        }
        Map<String, String> failures = new LinkedHashMap<>();
        for (OutboxEvent event : events) {
            try {
                send(event);
            } catch (Exception ex) {
                failures.put(event.id(), ex.getMessage());
            }
        }
        return failures;
    }
}
