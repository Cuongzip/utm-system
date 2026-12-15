package com.utm.flightops.mission.infrastructure.persistence.repository;

import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.domain.model.MissionScheduleType;
import com.utm.flightops.mission.domain.model.MissionStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface MissionRepository extends JpaRepository<Mission, String>, JpaSpecificationExecutor<Mission> {

    @EntityGraph(attributePaths = {"waypoints"})
    @Query("SELECT m FROM Mission m WHERE m.id = :id")
    Optional<Mission> findByIdWithWaypoints(@Param("id") String id);

    boolean existsByCode(String code);

    List<Mission> findByStatusAndScheduleTypeInAndScheduledAtLessThanEqual(
            MissionStatus status,
            Collection<MissionScheduleType> scheduleTypes,
            ZonedDateTime threshold);
}
