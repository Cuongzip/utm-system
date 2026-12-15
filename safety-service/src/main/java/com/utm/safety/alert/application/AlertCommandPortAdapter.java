package com.utm.safety.alert.application;

import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.alert.api.AlertTriggerCommand;
import com.utm.safety.alert.api.viewmodel.alert.AlertPostVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Slf4j
public class AlertCommandPortAdapter implements AlertCommandPort {

    private final AlertLifecycleUseCase lifecycleUseCase;
    private final TransactionTemplate requiresNewTxTemplate;

    public AlertCommandPortAdapter(
            AlertLifecycleUseCase lifecycleUseCase,
            ObjectProvider<PlatformTransactionManager> txManagerProvider) {
        this.lifecycleUseCase = lifecycleUseCase;
        PlatformTransactionManager txManager = txManagerProvider != null ? txManagerProvider.getIfAvailable() : null;
        if (txManager != null) {
            TransactionTemplate template = new TransactionTemplate(txManager);
            template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.requiresNewTxTemplate = template;
        } else {
            this.requiresNewTxTemplate = null;
        }
    }

    public static AlertCommandPortAdapter createForTest(
            AlertLifecycleUseCase lifecycleUseCase,
            PlatformTransactionManager txManager) {
        ObjectProvider<PlatformTransactionManager> provider = new ObjectProvider<>() {
            @Override
            public PlatformTransactionManager getIfAvailable() {
                return txManager;
            }
        };
        return new AlertCommandPortAdapter(lifecycleUseCase, provider);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void triggerAlert(AlertTriggerCommand command) {
        if (command == null || command.message() == null || command.message().isBlank()) {
            return;
        }
        AlertPostVm postVm = new AlertPostVm(
                command.alertType(),
                command.severity(),
                command.flightId(),
                command.droneId(),
                command.hubId(),
                command.conflictId(),
                command.incidentId(),
                command.message(),
                command.detailsJson());
        try {
            if (requiresNewTxTemplate != null) {
                requiresNewTxTemplate.executeWithoutResult(status -> lifecycleUseCase.createAlert(postVm));
            } else {
                lifecycleUseCase.createAlert(postVm);
            }
        } catch (Exception ex) {
            log.warn("In-process alert trigger failed for flight '{}' / drone '{}': {}",
                    command.flightId(), command.droneId(), ex.getMessage());
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int resolveByConflictId(String conflictId, String resolutionNotes) {
        if (conflictId == null || conflictId.isBlank()) {
            return 0;
        }
        try {
            Integer resolved = requiresNewTxTemplate != null
                    ? requiresNewTxTemplate.execute(status -> lifecycleUseCase.resolveByConflictId(conflictId, resolutionNotes))
                    : lifecycleUseCase.resolveByConflictId(conflictId, resolutionNotes);
            return resolved != null ? resolved : 0;
        } catch (Exception ex) {
            log.warn("In-process resolveByConflictId failed for conflict '{}': {}", conflictId, ex.getMessage());
            return 0;
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int resolveByIncidentId(String incidentId, String resolutionNotes) {
        if (incidentId == null || incidentId.isBlank()) {
            return 0;
        }
        try {
            Integer resolved = requiresNewTxTemplate != null
                    ? requiresNewTxTemplate.execute(status -> lifecycleUseCase.resolveByIncidentId(incidentId, resolutionNotes))
                    : lifecycleUseCase.resolveByIncidentId(incidentId, resolutionNotes);
            return resolved != null ? resolved : 0;
        } catch (Exception ex) {
            log.warn("In-process resolveByIncidentId failed for incident '{}': {}", incidentId, ex.getMessage());
            return 0;
        }
    }
}
