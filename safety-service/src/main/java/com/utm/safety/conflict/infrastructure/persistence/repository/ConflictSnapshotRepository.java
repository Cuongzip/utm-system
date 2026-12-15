package com.utm.safety.conflict.infrastructure.persistence.repository;

import com.utm.safety.conflict.infrastructure.persistence.entity.ConflictSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ConflictSnapshotRepository extends JpaRepository<ConflictSnapshot, String> {

    List<ConflictSnapshot> findByConflictIdOrderByRecordedAtAsc(String conflictId);
}
