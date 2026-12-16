package com.utm.flightops.flight.infrastructure.persistence.repository;

import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface FlightConformanceRepository extends JpaRepository<FlightConformance, String>, JpaSpecificationExecutor<FlightConformance> {
    Optional<FlightConformance> findByFlightId(String flightId);
    List<FlightConformance> findByFlightIdIn(Collection<String> flightIds);
    List<FlightConformance> findByStatus(ConformanceStatus status);
}
