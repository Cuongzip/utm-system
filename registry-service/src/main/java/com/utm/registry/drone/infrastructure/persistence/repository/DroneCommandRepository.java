package com.utm.registry.drone.infrastructure.persistence.repository;

import com.utm.registry.drone.domain.model.CommandStatus;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneCommand;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface DroneCommandRepository extends JpaRepository<DroneCommand, String>, JpaSpecificationExecutor<DroneCommand> {

    Optional<DroneCommand> findByIdAndDroneId(String id, String droneId);

    List<DroneCommand> findByDroneIdAndStatusInOrderByIssuedAtDesc(String droneId, Collection<CommandStatus> statuses);

    List<DroneCommand> findByFlightIdOrderByIssuedAtDesc(String flightId);
}
