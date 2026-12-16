package com.utm.starter.outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

@Slf4j
public class OutboxPublisher {

    public static final int DEFAULT_MAX_RETRIES = 10;

    private final OutboxEventRepository repository;
    private final OutboxEventSender sender;
    private final Supplier<TransactionOperations> transactionOperationsSupplier;
    private final int maxRetries;
    private volatile TransactionOperations cachedTransactionOperations;
    private volatile boolean transactionOperationsResolved;

    public OutboxPublisher(OutboxEventRepository repository, OutboxEventSender sender) {
        this(repository, sender, (Supplier<TransactionOperations>) null, DEFAULT_MAX_RETRIES);
    }

    public OutboxPublisher(OutboxEventRepository repository, OutboxEventSender sender, int maxRetries) {
        this(repository, sender, (Supplier<TransactionOperations>) null, maxRetries);
    }

    public OutboxPublisher(
            OutboxEventRepository repository,
            OutboxEventSender sender,
            TransactionOperations transactionOperations,
            int maxRetries) {
        this(repository, sender, transactionOperations != null ? () -> transactionOperations : null, maxRetries);
    }

    public OutboxPublisher(
            OutboxEventRepository repository,
            OutboxEventSender sender,
            Supplier<TransactionOperations> transactionOperationsSupplier,
            int maxRetries) {
        this.repository = Objects.requireNonNull(repository, "repository must not be null");
        this.sender = sender;
        this.transactionOperationsSupplier = transactionOperationsSupplier;
        this.maxRetries = maxRetries > 0 ? maxRetries : DEFAULT_MAX_RETRIES;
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
        Integer relayed = executeInClaimTransaction(() -> {
            List<OutboxEvent> batch = repository.claimPendingBatch(batchSize, maxRetries);
            if (batch == null || batch.isEmpty()) {
                return 0;
            }
            Map<String, String> failures = sender.sendBatch(batch);
            List<String> publishedIds = new ArrayList<>(batch.size());
            Map<String, String> failedById = new LinkedHashMap<>();
            for (OutboxEvent event : batch) {
                if (failures != null && failures.containsKey(event.id())) {
                    String error = failures.get(event.id());
                    log.warn("Failed to relay outbox event {} to topic {}: {}", event.id(), event.topic(), error);
                    failedById.put(event.id(), error);
                } else {
                    publishedIds.add(event.id());
                }
            }
            if (!publishedIds.isEmpty()) {
                repository.markPublishedBatch(publishedIds, Instant.now());
            }
            if (!failedById.isEmpty()) {
                repository.markFailedBatch(failedById);
            }
            return publishedIds.size();
        });
        return relayed != null ? relayed : 0;
    }

    private <T> T executeInClaimTransaction(Supplier<T> action) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            return action.get();
        }
        TransactionOperations tx = resolveTransactionOperations();
        if (tx != null) {
            return tx.execute(status -> action.get());
        }
        return repository.executeInClaimTransaction(action);
    }

    private TransactionOperations resolveTransactionOperations() {
        if (transactionOperationsSupplier == null) {
            return null;
        }
        if (!transactionOperationsResolved) {
            synchronized (this) {
                if (!transactionOperationsResolved) {
                    cachedTransactionOperations = transactionOperationsSupplier.get();
                    transactionOperationsResolved = true;
                }
            }
        }
        return cachedTransactionOperations;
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
