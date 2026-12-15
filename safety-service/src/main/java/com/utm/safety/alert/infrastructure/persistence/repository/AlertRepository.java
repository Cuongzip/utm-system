package com.utm.safety.alert.infrastructure.persistence.repository;

import com.utm.safety.alert.domain.model.AlertStatus;
import com.utm.safety.alert.domain.model.AlertType;
import com.utm.safety.alert.infrastructure.persistence.entity.Alert;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface AlertRepository extends JpaRepository<Alert, String>, JpaSpecificationExecutor<Alert> {

    List<Alert> findByStatusNotOrderByCreatedOnDesc(AlertStatus status);

    List<Alert> findByConflictIdAndStatusIn(String conflictId, Collection<AlertStatus> statuses);

    List<Alert> findByIncidentIdAndStatusIn(String incidentId, Collection<AlertStatus> statuses);

    Optional<Alert> findFirstByAlertTypeAndFlightIdAndDroneIdAndStatusInOrderByCreatedOnDesc(
            AlertType alertType, String flightId, String droneId, Collection<AlertStatus> statuses);
}
