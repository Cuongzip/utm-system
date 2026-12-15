package com.utm.safety.conflict.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictSnapshotVm;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.infrastructure.mapper.ConflictSnapshotMapper;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.conflict.infrastructure.persistence.entity.ConflictSnapshot;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ConflictSnapshotServiceImpl implements ConflictSnapshotService {

    private final ConflictSnapshotRepository conflictSnapshotRepository;
    private final ConflictRepository conflictRepository;
    private final ConflictSnapshotMapper conflictSnapshotMapper;

    @Override
    @Transactional(readOnly = true)
    public List<ConflictSnapshotVm> getSnapshotsByConflictId(String conflictId) {
        if (!conflictRepository.existsById(conflictId)) {
            throw new NotFoundException(MessageCode.CONFLICT_NOT_FOUND, "id", conflictId);
        }
        List<ConflictSnapshot> snapshots = conflictSnapshotRepository.findByConflictIdOrderByRecordedAtAsc(conflictId);
        return conflictSnapshotMapper.toVmList(snapshots);
    }

    @Override
    @Transactional
    public void recordSnapshot(
            Conflict conflict,
            Double pLat, Double pLon, Double pAlt,
            Double sLat, Double sLon, Double sAlt,
            Double distHoriz, Double distVert,
            Integer timeToConflict,
            ConflictSeverity severity) {
        if (conflict == null) {
            return;
        }
        ConflictSnapshot snapshot = conflictSnapshotMapper.toEntity(
                conflict, pLat, pLon, pAlt, sLat, sLon, sAlt, distHoriz, distVert, timeToConflict, severity);
        conflictSnapshotRepository.save(snapshot);
    }
}
