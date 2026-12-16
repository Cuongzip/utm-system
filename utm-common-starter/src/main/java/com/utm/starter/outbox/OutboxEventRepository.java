package com.utm.starter.outbox;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

public interface OutboxEventRepository {

    OutboxEvent save(OutboxEvent event);

    List<OutboxEvent> findPendingBatch(int limit);

    default List<OutboxEvent> claimPendingBatch(int limit, int maxRetries) {
        return findPendingBatch(limit);
    }

    void markPublished(String id, Instant publishedAt);

    default void markPublishedBatch(List<String> ids, Instant publishedAt) {
        if (ids == null) {
            return;
        }
        for (String id : ids) {
            markPublished(id, publishedAt);
        }
    }

    void markFailed(String id, String errorMessage);

    default void markFailedBatch(Map<String, String> errorsById) {
        if (errorsById == null) {
            return;
        }
        errorsById.forEach(this::markFailed);
    }

    default <T> T executeInClaimTransaction(Supplier<T> action) {
        return action.get();
    }
}
