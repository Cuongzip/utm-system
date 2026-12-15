package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.conflict.ConflictPostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictResolutionAdviceVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictResolvePostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictVm;
import com.utm.safety.conflict.domain.model.ResolutionStrategy;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ConflictServiceImpl implements ConflictService {

    private final ConflictLifecycleUseCase lifecycleUseCase;
    private final ConflictResolutionUseCase resolutionUseCase;
    private final ConflictAdviceUseCase adviceUseCase;
    private final ConflictAutoResumeCoordinator autoResumeCoordinator;

    public ConflictServiceImpl(
            ConflictLifecycleUseCase lifecycleUseCase,
            ConflictResolutionUseCase resolutionUseCase,
            ConflictAdviceUseCase adviceUseCase,
            ConflictAutoResumeCoordinator autoResumeCoordinator) {
        this.lifecycleUseCase = lifecycleUseCase;
        this.resolutionUseCase = resolutionUseCase;
        this.adviceUseCase = adviceUseCase;
        this.autoResumeCoordinator = autoResumeCoordinator;
    }

    @Override
    public List<ConflictVm> getAllConflicts(String status, String severity, String flightId) {
        return lifecycleUseCase.getAllConflicts(status, severity, flightId);
    }

    @Override
    public List<ConflictVm> getActiveConflicts() {
        return lifecycleUseCase.getActiveConflicts();
    }

    @Override
    public ConflictVm getConflictById(String id) {
        return lifecycleUseCase.getConflictById(id);
    }

    @Override
    public ConflictVm createConflict(ConflictPostVm postVm, String createdBy) {
        return lifecycleUseCase.createConflict(postVm, createdBy);
    }

    @Override
    public ConflictVm acknowledgeConflict(String id, String acknowledgedBy) {
        return lifecycleUseCase.acknowledgeConflict(id, acknowledgedBy);
    }

    @Override
    public ConflictVm resolveConflict(String id, ConflictResolvePostVm resolveVm, String resolvedBy) {
        return resolutionUseCase.resolveConflict(id, resolveVm, resolvedBy);
    }

    @Override
    public int resolveConformanceConflictsByFlight(String flightId, String reason) {
        return lifecycleUseCase.resolveConformanceConflictsByFlight(flightId, reason);
    }

    @Override
    public ConflictResolutionAdviceVm getResolutionAdvice(String conflictId) {
        return adviceUseCase.getResolutionAdvice(conflictId);
    }

    public void executeAutoResume(
            String conflictId, String flightId, String partnerFlightId, String droneId,
            ResolutionStrategy strategy, String expectedArrivalHubId, int delaySeconds, int remainingDeferrals) {
        autoResumeCoordinator.executeAutoResume(
                conflictId, flightId, partnerFlightId, droneId, strategy,
                expectedArrivalHubId, delaySeconds, remainingDeferrals);
    }

    public void shutdownScheduler() {
        autoResumeCoordinator.shutdownScheduler();
    }
}
