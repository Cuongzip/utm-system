package com.utm.registry.hub.infrastructure.persistence.repository;

import com.utm.registry.hub.infrastructure.persistence.entity.HubActiveFlightProjection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;

@Repository
public interface HubActiveFlightProjectionRepository extends JpaRepository<HubActiveFlightProjection, String> {

    List<String> ACTIVE_FLIGHT_STATUSES = List.of("AUTHORIZED", "ACTIVE", "DIVERTED", "EMERGENCY_LANDING");

    @Query("""
            SELECT COUNT(p) FROM HubActiveFlightProjection p
            WHERE p.status IN :statuses
              AND (p.departureHubId = :hubId OR p.arrivalHubId = :hubId)
            """)
    long countActiveByHubId(@Param("hubId") String hubId, @Param("statuses") Collection<String> statuses);

    default boolean hasActiveFlightsAtHub(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return false;
        }
        return countActiveByHubId(hubId.trim(), ACTIVE_FLIGHT_STATUSES) > 0;
    }

    default int countActiveFlightsAtHub(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return 0;
        }
        long count = countActiveByHubId(hubId.trim(), ACTIVE_FLIGHT_STATUSES);
        return (int) Math.min(Math.max(0L, count), Integer.MAX_VALUE);
    }
}
