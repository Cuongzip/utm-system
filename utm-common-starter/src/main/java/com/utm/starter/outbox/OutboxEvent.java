package com.utm.starter.outbox;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record OutboxEvent(
        String id,
        String aggregateType,
        String aggregateId,
        String eventType,
        String topic,
        String payload,
        OutboxStatus status,
        int retryCount,
        Instant createdAt,
        Instant publishedAt,
        String lastError
) {
    public enum OutboxStatus {
        PENDING,
        PUBLISHED,
        FAILED
    }

    public OutboxEvent {
        id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id;
        Objects.requireNonNull(aggregateType, "aggregateType must not be null");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        Objects.requireNonNull(eventType, "eventType must not be null");
        Objects.requireNonNull(topic, "topic must not be null");
        Objects.requireNonNull(payload, "payload must not be null");
        status = status == null ? OutboxStatus.PENDING : status;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }

    public static OutboxEvent pending(
            String aggregateType,
            String aggregateId,
            String eventType,
            String topic,
            String payload) {
        return new OutboxEvent(
                UUID.randomUUID().toString(),
                aggregateType,
                aggregateId,
                eventType,
                topic,
                payload,
                OutboxStatus.PENDING,
                0,
                Instant.now(),
                null,
                null
        );
    }
}
