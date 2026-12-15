package com.utm.safety.emergency.application;

import com.utm.safety.emergency.domain.model.IncidentTimelineEntry;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

@Component
public class EmergencyTransactionSupport {

    private final TransactionTemplate transactionTemplate;

    public EmergencyTransactionSupport(ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.transactionTemplate = transactionTemplateProvider != null
                ? transactionTemplateProvider.getIfAvailable()
                : null;
    }

    public <T> T runInTransaction(Supplier<T> work) {
        return transactionTemplate != null ? transactionTemplate.execute(status -> work.get()) : work.get();
    }

    public void runAfterCommit(Runnable task) {
        if (task == null) {
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    runOnCleanVirtualThread(task);
                }
            });
        } else {
            task.run();
        }
    }

    private static void runOnCleanVirtualThread(Runnable task) {
        SecurityContext callerContext = SecurityContextHolder.getContext();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture.runAsync(() -> {
                try {
                    if (callerContext != null) {
                        SecurityContextHolder.setContext(callerContext);
                    } else {
                        SecurityContextHolder.clearContext();
                    }
                    task.run();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }, executor).join();
        }
    }

    public void appendTimeline(EmergencyIncident incident, String event, Map<String, Object> data) {
        List<IncidentTimelineEntry> timeline = incident.getTimeline() != null
                ? new ArrayList<>(incident.getTimeline())
                : new ArrayList<>();
        timeline.add(new IncidentTimelineEntry(ZonedDateTime.now().toString(), event, data));
        incident.setTimeline(timeline);
    }
}
