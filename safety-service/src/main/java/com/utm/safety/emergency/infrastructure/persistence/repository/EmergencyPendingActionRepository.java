package com.utm.safety.emergency.infrastructure.persistence.repository;

import com.utm.safety.emergency.domain.model.PendingActionStatus;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyPendingAction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EmergencyPendingActionRepository extends JpaRepository<EmergencyPendingAction, String> {

    Optional<EmergencyPendingAction> findByIncidentId(String incidentId);

    List<EmergencyPendingAction> findByStatusOrderByTimeoutAtAsc(PendingActionStatus status);

    List<EmergencyPendingAction> findByDroneIdAndStatus(String droneId, PendingActionStatus status);

    void deleteByIncidentId(String incidentId);
}
