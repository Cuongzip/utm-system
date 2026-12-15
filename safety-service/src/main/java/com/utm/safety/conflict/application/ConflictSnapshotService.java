package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.conflict.ConflictSnapshotVm;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;

import java.util.List;

public interface ConflictSnapshotService {

    List<ConflictSnapshotVm> getSnapshotsByConflictId(String conflictId);

    void recordSnapshot(
            Conflict conflict,
            Double pLat, Double pLon, Double pAlt,
            Double sLat, Double sLon, Double sAlt,
            Double distHoriz, Double distVert,
            Integer timeToConflict,
            ConflictSeverity severity);
}
