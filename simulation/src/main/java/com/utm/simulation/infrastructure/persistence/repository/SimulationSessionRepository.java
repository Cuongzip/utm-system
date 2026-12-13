package com.utm.simulation.infrastructure.persistence.repository;

import com.utm.simulation.domain.model.SimulationStatus;
import com.utm.simulation.infrastructure.persistence.entity.SimulationSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface SimulationSessionRepository
        extends JpaRepository<SimulationSession, String>, JpaSpecificationExecutor<SimulationSession> {
    List<SimulationSession> findByStatusIn(Collection<SimulationStatus> statuses);
    List<SimulationSession> findByStatusInOrderByCreatedOnDesc(Collection<SimulationStatus> statuses);
    boolean existsByDroneIdAndStatusIn(String droneId, Collection<SimulationStatus> statuses);
    boolean existsByFlightIdAndStatusIn(String flightId, Collection<SimulationStatus> statuses);
}
