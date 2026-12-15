package com.utm.emergency.application;

import com.utm.emergency.domain.model.IncidentTimelineEntry;
import com.utm.emergency.infrastructure.persistence.entity.EmergencyIncident;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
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
