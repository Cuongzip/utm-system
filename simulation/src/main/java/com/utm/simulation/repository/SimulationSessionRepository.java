package com.utm.simulation.repository;

import com.utm.simulation.model.SimulationSession;
import com.utm.simulation.model.enumeration.SimulationStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface SimulationSessionRepository extends JpaRepository<SimulationSession, String>, JpaSpecificationExecutor<SimulationSession> {
    List<SimulationSession> findByStatusIn(Collection<SimulationStatus> statuses);
    List<SimulationSession> findByStatusInOrderByCreatedOnDesc(Collection<SimulationStatus> statuses);
    boolean existsByDroneIdAndStatusIn(String droneId, Collection<SimulationStatus> statuses);
    boolean existsByFlightIdAndStatusIn(String flightId, Collection<SimulationStatus> statuses);
}
