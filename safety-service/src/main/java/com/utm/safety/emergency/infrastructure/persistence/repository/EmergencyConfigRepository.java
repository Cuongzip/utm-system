package com.utm.safety.emergency.infrastructure.persistence.repository;

import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface EmergencyConfigRepository extends JpaRepository<EmergencyConfig, String> {

    Optional<EmergencyConfig> findByKey(String key);
}