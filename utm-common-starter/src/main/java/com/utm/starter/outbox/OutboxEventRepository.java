package com.utm.starter.outbox;

import java.time.Instant;
import java.util.List;

public interface OutboxEventRepository {

    OutboxEvent save(OutboxEvent event);

    List<OutboxEvent> findPendingBatch(int limit);

    void markPublished(String id, Instant publishedAt);

    void markFailed(String id, String errorMessage);
}
