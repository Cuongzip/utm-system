package com.utm.safety.conflict.infrastructure.persistence.repository;

import com.utm.safety.conflict.domain.model.ConflictStatus;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface ConflictRepository extends JpaRepository<Conflict, String>, JpaSpecificationExecutor<Conflict> {

    List<Conflict> findAllByOrderByDetectedAtDesc();

    List<Conflict> findByStatusInOrderByDetectedAtDesc(Collection<ConflictStatus> statuses);

    List<Conflict> findByPrimaryFlightIdAndStatusIn(String primaryFlightId, Collection<ConflictStatus> statuses);

    @Query("""
                SELECT c FROM Conflict c
                WHERE c.status IN :statuses
                ORDER BY
                    CASE c.severity
                        WHEN com.utm.safety.conflict.domain.model.ConflictSeverity.EMERGENCY THEN 1
                        WHEN com.utm.safety.conflict.domain.model.ConflictSeverity.CRITICAL THEN 2
                        WHEN com.utm.safety.conflict.domain.model.ConflictSeverity.HIGH THEN 3
                        WHEN com.utm.safety.conflict.domain.model.ConflictSeverity.WARNING THEN 4
                        WHEN com.utm.safety.conflict.domain.model.ConflictSeverity.MEDIUM THEN 5
                        ELSE 6
                    END ASC,
                    c.detectedAt DESC
            """)
    List<Conflict> findActivePrioritized(@Param("statuses") Collection<ConflictStatus> statuses);

    @Query("""
                SELECT c FROM Conflict c
                WHERE c.primaryFlightId IN (:flightA, :flightB)
                  AND c.status IN :statuses
                  AND ((c.primaryFlightId = :flightA AND c.secondaryFlightId = :flightB)
                   OR (c.primaryFlightId = :flightB AND c.secondaryFlightId = :flightA))
                ORDER BY c.detectedAt DESC
            """)
    List<Conflict> findActiveBetweenFlights(
            @Param("flightA") String flightA,
            @Param("flightB") String flightB,
            @Param("statuses") Collection<ConflictStatus> statuses);

    @Query("""
                SELECT c FROM Conflict c
                WHERE (c.primaryFlightId = :flightId OR c.secondaryFlightId = :flightId)
                  AND c.secondaryFlightId IS NOT NULL
                  AND c.status IN :statuses
                ORDER BY c.detectedAt DESC
            """)
    List<Conflict> findActivePairConflictsForFlight(
            @Param("flightId") String flightId,
            @Param("statuses") Collection<ConflictStatus> statuses);
}
