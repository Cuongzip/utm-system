package com.utm.flightops.fleet.infrastructure.persistence.repository;

import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetConfiguration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FleetConfigurationRepository extends JpaRepository<FleetConfiguration, String> {

    boolean existsByNameIgnoreCase(String name);

    Optional<FleetConfiguration> findFirstByIsActiveTrue();

    List<FleetConfiguration> findAllByOrderByIsActiveDescIsPresetDescNameAsc();

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE FleetConfiguration c SET c.isActive = false WHERE c.isActive = true")
    int deactivateAll();
}
