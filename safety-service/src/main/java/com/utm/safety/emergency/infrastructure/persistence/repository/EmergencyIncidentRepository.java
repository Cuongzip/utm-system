package com.utm.safety.emergency.infrastructure.persistence.repository;

import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface EmergencyIncidentRepository
        extends JpaRepository<EmergencyIncident, String>, JpaSpecificationExecutor<EmergencyIncident> {

    boolean existsByIncidentNumber(String incidentNumber);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM EmergencyIncident i WHERE i.id = :id")
    Optional<EmergencyIncident> findByIdForUpdate(@Param("id") String id);

    Optional<EmergencyIncident> findByIncidentNumber(String incidentNumber);

    Optional<EmergencyIncident> findFirstByDroneIdAndEmergencyTypeAndStatusInOrderByDetectedAtDesc(
            String droneId, EmergencyType emergencyType, Collection<IncidentStatus> statuses);

    List<EmergencyIncident> findByDroneIdAndStatusInOrderByDetectedAtDesc(
            String droneId, Collection<IncidentStatus> statuses);

    List<EmergencyIncident> findByStatusInOrderByDetectedAtDesc(Collection<IncidentStatus> statuses);

    List<EmergencyIncident> findByFlightIdAndStatusIn(String flightId, Collection<IncidentStatus> statuses);

    @Query("SELECT i.status as status, COUNT(i) as count FROM EmergencyIncident i " +
            "WHERE i.detectedAt >= :from AND i.detectedAt <= :to " +
            "GROUP BY i.status")
    List<Object[]> countByStatusGrouped(@Param("from") ZonedDateTime from, @Param("to") ZonedDateTime to);

    @Query("SELECT i.emergencyType as type, COUNT(i) as count FROM EmergencyIncident i " +
            "WHERE i.detectedAt >= :from AND i.detectedAt <= :to " +
            "GROUP BY i.emergencyType")
    List<Object[]> countByTypeGrouped(@Param("from") ZonedDateTime from, @Param("to") ZonedDateTime to);

    @Query("SELECT i.severity as severity, COUNT(i) as count FROM EmergencyIncident i " +
            "WHERE i.detectedAt >= :from AND i.detectedAt <= :to " +
            "GROUP BY i.severity")
    List<Object[]> countBySeverityGrouped(@Param("from") ZonedDateTime from, @Param("to") ZonedDateTime to);

    @Query("SELECT i.droneId as droneId, COUNT(i) as count FROM EmergencyIncident i " +
            "WHERE i.detectedAt >= :from AND i.detectedAt <= :to " +
            "GROUP BY i.droneId ORDER BY count DESC")
    List<Object[]> countByDroneGrouped(@Param("from") ZonedDateTime from, @Param("to") ZonedDateTime to);

    @Query("SELECT i.actionSuccess as success, COUNT(i) as count FROM EmergencyIncident i " +
            "WHERE i.status = com.utm.safety.emergency.domain.model.IncidentStatus.RESOLVED " +
            "AND i.detectedAt >= :from AND i.detectedAt <= :to " +
            "GROUP BY i.actionSuccess")
    List<Object[]> countByResolutionGrouped(@Param("from") ZonedDateTime from, @Param("to") ZonedDateTime to);

    @Query(value = "SELECT COALESCE(AVG(EXTRACT(EPOCH FROM (action_started_at - detected_at))), 0.0) " +
            "FROM emergency.emergency_incidents " +
            "WHERE action_started_at IS NOT NULL AND detected_at >= :from AND detected_at <= :to",
            nativeQuery = true)
    Double calculateAvgResponseTimeSeconds(@Param("from") ZonedDateTime from, @Param("to") ZonedDateTime to);
}
