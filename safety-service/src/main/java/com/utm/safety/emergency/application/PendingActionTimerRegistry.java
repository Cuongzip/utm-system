package com.utm.safety.emergency.application;

import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.PendingActionStatus;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyPendingAction;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyPendingActionRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiFunction;
import java.util.function.Consumer;

@Component
@Slf4j
public class PendingActionTimerRegistry {

    public record TimerHandle(ScheduledFuture<?> future, EmergencyIncident snapshot, EmergencyProtocol protocol) {
    }

    private final EmergencyPendingActionRepository pendingActionRepo;
    private final EmergencyIncidentRepository incidentRepo;
    private final Map<String, TimerHandle> activeTimers = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4, Thread.ofVirtual().factory());

    public PendingActionTimerRegistry(
            EmergencyPendingActionRepository pendingActionRepo,
            EmergencyIncidentRepository incidentRepo) {
        this.pendingActionRepo = pendingActionRepo;
        this.incidentRepo = incidentRepo;
    }

    public void recoverPendingConfirmations(
            BiFunction<EmergencyType, EmergencySeverity, EmergencyProtocol> protocolLookup,
            Consumer<String> onTimeout) {
        try {
            List<EmergencyPendingAction> persisted = pendingActionRepo.findByStatusOrderByTimeoutAtAsc(PendingActionStatus.PENDING);
            ZonedDateTime now = ZonedDateTime.now();
            Set<String> recoveredIncidentIds = new HashSet<>();
            if (persisted != null && !persisted.isEmpty()) {
                for (EmergencyPendingAction pa : persisted) {
                    EmergencyIncident incident = incidentRepo.findById(pa.getIncidentId()).orElse(null);
                    if (incident == null || incident.getStatus() != IncidentStatus.PENDING_CONFIRMATION) {
                        pa.setStatus(PendingActionStatus.CANCELLED);
                        pendingActionRepo.save(pa);
                        continue;
                    }
                    EmergencyProtocol protocol = protocolLookup.apply(incident.getEmergencyType(), incident.getSeverity());
                    long delaySec = pa.getTimeoutAt() != null
                            ? Math.max(0L, Duration.between(now, pa.getTimeoutAt()).getSeconds())
                            : 0L;
                    schedule(pa.getIncidentId(), incident, protocol, delaySec, onTimeout);
                    recoveredIncidentIds.add(pa.getIncidentId());
                }
            }
            List<EmergencyIncident> pending = incidentRepo.findByStatusInOrderByDetectedAtDesc(List.of(IncidentStatus.PENDING_CONFIRMATION));
            if (pending != null && !pending.isEmpty()) {
                for (EmergencyIncident incident : pending) {
                    if (incident == null || recoveredIncidentIds.contains(incident.getId())) continue;
                    EmergencyProtocol protocol = protocolLookup.apply(incident.getEmergencyType(), incident.getSeverity());
                    if (protocol == null) continue;
                    ZonedDateTime timeoutAt = incident.getConfirmationTimeoutAt() != null
                            ? incident.getConfirmationTimeoutAt()
                            : now.plusSeconds(Math.max(1, protocol.getConfirmationTimeoutSeconds()));
                    ResponseAction action = incident.getResponseAction() != null ? incident.getResponseAction() : protocol.getResponseAction();
                    upsertPendingRecord(incident, protocol, action, timeoutAt);
                    schedule(incident.getId(), incident, protocol,
                            Math.max(0L, Duration.between(now, timeoutAt).getSeconds()), onTimeout);
                    recoveredIncidentIds.add(incident.getId());
                }
            }
            if (!recoveredIncidentIds.isEmpty()) {
                log.info("Recovered {} pending emergency confirmation(s) on startup", recoveredIncidentIds.size());
            }
        } catch (Exception ex) {
            log.warn("Failed to recover pending emergency confirmations on startup: {}", ex.getMessage());
        }
    }

    public TimerHandle getHandle(String incidentId) {
        return activeTimers.get(incidentId);
    }

    public TimerHandle removeAndCancel(String incidentId, boolean mayInterruptIfRunning) {
        TimerHandle handle = activeTimers.remove(incidentId);
        if (handle != null && handle.future() != null) {
            handle.future().cancel(mayInterruptIfRunning);
        }
        return handle;
    }

    public TimerHandle removeHandle(String incidentId) {
        return activeTimers.remove(incidentId);
    }

    public void schedule(
            String incidentId,
            EmergencyIncident incident,
            EmergencyProtocol protocol,
            long delaySec,
            Consumer<String> onTimeout) {
        TimerHandle existing = activeTimers.remove(incidentId);
        if (existing != null && existing.future() != null) {
            existing.future().cancel(false);
        }
        ScheduledFuture<?> future = scheduler.schedule(() -> {
            try {
                onTimeout.accept(incidentId);
            } catch (ObjectOptimisticLockingFailureException ex) {
                log.warn("Confirmation timeout skipped for incident {} due to concurrent update: {}",
                        incidentId, ex.getMessage());
            } catch (Exception ex) {
                log.error("Error executing confirmation timeout for incident {}: {}", incidentId, ex.getMessage());
            }
        }, delaySec, TimeUnit.SECONDS);
        TimerHandle replaced = activeTimers.put(incidentId, new TimerHandle(future, incident, protocol));
        if (replaced != null && replaced.future() != null) {
            replaced.future().cancel(false);
        }
    }

    public void upsertPendingRecord(
            EmergencyIncident incident, EmergencyProtocol protocol, ResponseAction action, ZonedDateTime timeoutAt) {
        EmergencyPendingAction entity = pendingActionRepo.findByIncidentId(incident.getId())
                .orElseGet(EmergencyPendingAction::new);
        entity.setIncidentId(incident.getId());
        entity.setDroneId(incident.getDroneId());
        entity.setProtocolId(protocol != null ? protocol.getId() : incident.getProtocolId());
        entity.setResponseAction(action);
        entity.setFallbackAction(protocol != null ? protocol.getFallbackAction() : null);
        entity.setAutoExecuteOnTimeout(protocol == null || protocol.isAutoExecuteOnTimeout());
        entity.setTimeoutAt(timeoutAt);
        entity.setStatus(PendingActionStatus.PENDING);
        pendingActionRepo.save(entity);
    }

    @PreDestroy
    public void destroy() {
        scheduler.shutdownNow();
    }
}
