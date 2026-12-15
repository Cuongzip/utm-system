package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.conflict.ConflictPostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictResolutionAdviceVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictResolvePostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictVm;

import java.util.List;

public interface ConflictService {

    List<ConflictVm> getAllConflicts(String status, String severity, String flightId);

    List<ConflictVm> getActiveConflicts();

    ConflictVm getConflictById(String id);

    ConflictVm createConflict(ConflictPostVm postVm, String createdBy);

    ConflictVm acknowledgeConflict(String id, String acknowledgedBy);

    ConflictVm resolveConflict(String id, ConflictResolvePostVm resolveVm, String resolvedBy);

    default int resolveConformanceConflictsByFlight(String flightId, String reason) {
        return 0;
    }

    default ConflictResolutionAdviceVm getResolutionAdvice(String conflictId) {
        throw new UnsupportedOperationException("getResolutionAdvice not implemented");
    }
}
