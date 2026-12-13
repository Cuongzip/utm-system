package com.utm.connectivity.repository;

import com.utm.connectivity.model.ConnectivityActiveFlightProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.Optional;

@Repository
public interface ConnectivityActiveFlightProjectionRepository
        extends JpaRepository<ConnectivityActiveFlightProjection, String> {

    Optional<ConnectivityActiveFlightProjection> findFirstByDroneIdAndStatusInOrderByLastEventAtDesc(
            String droneId,
            Collection<String> statuses);
}
