package com.utm.starter.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Slf4j
public class OutboxPublisher {

    private final OutboxEventRepository repository;
    private final OutboxEventSender sender;

    public OutboxPublisher(OutboxEventRepository repository, OutboxEventSender sender) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.sender = sender;
    }

    public OutboxEvent publish(OutboxEvent event) {
        OutboxEvent persisted = repository.save(event);
        if (sender == null) {
            return persisted;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatchQuietly(persisted);
                }
            });
        } else {
            dispatchQuietly(persisted);
        }
        return persisted;
    }

    public int relayPendingBatch(int batchSize) {
        if (sender == null) {
            return 0;
        }
        List<OutboxEvent> batch = repository.findPendingBatch(batchSize);
        int publishedCount = 0;
        for (OutboxEvent event : batch) {
            if (dispatchQuietly(event)) {
                publishedCount++;
            }
        }
        return publishedCount;
    }

    private boolean dispatchQuietly(OutboxEvent event) {
        try {
            sender.send(event);
            repository.markPublished(event.id(), Instant.now());
            return true;
        } catch (Exception ex) {
            log.warn("Failed to relay outbox event {} to topic {}: {}", event.id(), event.topic(), ex.getMessage());
            repository.markFailed(event.id(), ex.getMessage());
            return false;
        }
    }
}
