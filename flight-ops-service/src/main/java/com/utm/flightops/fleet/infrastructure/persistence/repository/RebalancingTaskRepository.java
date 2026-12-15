package com.utm.flightops.fleet.infrastructure.persistence.repository;

import com.utm.flightops.fleet.infrastructure.persistence.entity.RebalancingTask;
import com.utm.flightops.fleet.domain.model.RebalancingStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface RebalancingTaskRepository extends JpaRepository<RebalancingTask, String> {

    long countByStatus(RebalancingStatus status);

    List<RebalancingTask> findByStatusOrderByPriorityDescCreatedOnAsc(RebalancingStatus status);

    List<RebalancingTask> findByStatusInOrderByPriorityDescCreatedOnAsc(Collection<RebalancingStatus> statuses);

    List<RebalancingTask> findAllByOrderByCreatedOnDesc(Pageable pageable);

    List<RebalancingTask> findByStatusAndCompletedAtAfter(RebalancingStatus status, ZonedDateTime completedAt);

    Optional<RebalancingTask> findFirstByRepositioningFlightIdAndStatus(String flightId, RebalancingStatus status);

    Optional<RebalancingTask> findFirstByDroneIdAndStatusOrderByCreatedOnDesc(String droneId, RebalancingStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE RebalancingTask t SET t.status = :newStatus, t.startedAt = :startedAt WHERE t.id = :id AND t.status = :expectedStatus")
    int transitionStatus(
            @Param("id") String id,
            @Param("expectedStatus") RebalancingStatus expectedStatus,
            @Param("newStatus") RebalancingStatus newStatus,
            @Param("startedAt") ZonedDateTime startedAt);
}
