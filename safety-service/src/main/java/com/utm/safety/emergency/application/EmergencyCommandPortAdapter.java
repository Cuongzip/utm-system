package com.utm.safety.emergency.application;

import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.safety.emergency.api.CollisionIncidentCommand;
import com.utm.safety.emergency.api.EmergencyCommandPort;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@Slf4j
public class EmergencyCommandPortAdapter implements EmergencyCommandPort {

    private final EmergencyIncidentService incidentService;
    private final TransactionTemplate requiresNewTxTemplate;

    public EmergencyCommandPortAdapter(
            EmergencyIncidentService incidentService,
            ObjectProvider<PlatformTransactionManager> txManagerProvider) {
        this.incidentService = incidentService;
        PlatformTransactionManager txManager = txManagerProvider != null ? txManagerProvider.getIfAvailable() : null;
        if (txManager != null) {
            TransactionTemplate template = new TransactionTemplate(txManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.requiresNewTxTemplate = template;
        } else {
            this.requiresNewTxTemplate = null;
        }
    }

    public static EmergencyCommandPortAdapter createForTest(
            EmergencyIncidentService incidentService,
            PlatformTransactionManager txManager) {
        ObjectProvider<PlatformTransactionManager> provider = new ObjectProvider<>() {
            @Override
            public PlatformTransactionManager getIfAvailable() {
                return txManager;
            }
        };
        return new EmergencyCommandPortAdapter(incidentService, provider);
    }

    @Override
    public void reportCollisionIncident(CollisionIncidentCommand command) {
        if (command == null || command.droneId() == null || command.droneId().isBlank()) {
            return;
        }
        EmergencyType type = EmergencyType.fromValue(command.emergencyType());
        if (type == null) {
            type = EmergencyType.COLLISION_AIRCRAFT;
        }
        EmergencySeverity severity = EmergencySeverity.fromValue(command.severity());
        if (severity == null) {
            severity = EmergencySeverity.CRITICAL;
        }
        EmergencyIncidentPostVm postVm = new EmergencyIncidentPostVm(
                null,
                command.droneId().trim(),
                command.flightId(),
                type,
                severity,
                command.message() != null ? command.message() : "Collision incident reported by conflict detector",
                command.detectionData(),
                command.latitude(),
                command.longitude(),
                command.altitude());
        try {
            if (TransactionSynchronizationManager.isActualTransactionActive()
                    || TransactionSynchronizationManager.isSynchronizationActive()) {
                runIsolatedFromCallerTransaction(() -> incidentService.createIncident(postVm, "conflict-acas"));
            } else {
                incidentService.createIncident(postVm, "conflict-acas");
            }
            log.warn("Recorded NMAC blackbox incident in-process for conflict '{}' (flight '{}', drone '{}', action={})",
                    command.conflictId(), command.flightId(), command.droneId(), command.executedAction());
        } catch (DuplicatedException ex) {
            log.debug("Active collision incident already exists for drone '{}' / conflict '{}'",
                    command.droneId(), command.conflictId());
        } catch (Exception ex) {
            log.warn("In-process collision incident report failed for conflict '{}' / drone '{}': {}",
                    command.conflictId(), command.droneId(), ex.getMessage());
        }
    }

    @Override
    public int resolveIncidentsByConflict(String conflictId, String resolutionNotes) {
        if (conflictId == null || conflictId.isBlank()) {
            return 0;
        }
        try {
            Integer count = requiresNewTxTemplate != null
                    ? requiresNewTxTemplate.execute(
                            status -> incidentService.resolveIncidentsByConflict(conflictId, resolutionNotes))
                    : incidentService.resolveIncidentsByConflict(conflictId, resolutionNotes);
            return count != null ? count : 0;
        } catch (Exception ex) {
            log.warn("In-process resolveIncidentsByConflict failed for conflict '{}': {}", conflictId, ex.getMessage());
            return 0;
        }
    }

    private static void runIsolatedFromCallerTransaction(Runnable action) {
        SecurityContext callerContext = SecurityContextHolder.getContext();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture.runAsync(() -> {
                try {
                    if (callerContext != null) {
                        SecurityContextHolder.setContext(callerContext);
                    } else {
                        SecurityContextHolder.clearContext();
                    }
                    action.run();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }, executor).join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException runtimeEx) {
                throw runtimeEx;
            }
            throw ex;
        }
    }
}
