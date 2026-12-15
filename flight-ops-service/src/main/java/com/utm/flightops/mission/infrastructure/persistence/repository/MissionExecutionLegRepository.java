package com.utm.flightops.mission.infrastructure.persistence.repository;

import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecutionLeg;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface MissionExecutionLegRepository extends JpaRepository<MissionExecutionLeg, String> {

    List<MissionExecutionLeg> findByExecutionIdOrderByLegIndexAsc(String executionId);

    List<MissionExecutionLeg> findByExecutionIdInOrderByExecutionIdAscLegIndexAsc(Collection<String> executionIds);

    Optional<MissionExecutionLeg> findByFlightId(String flightId);

    Optional<MissionExecutionLeg> findByExecutionIdAndLegIndex(String executionId, Integer legIndex);
}
