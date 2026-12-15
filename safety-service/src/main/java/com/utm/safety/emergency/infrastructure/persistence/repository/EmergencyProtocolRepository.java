package com.utm.safety.emergency.infrastructure.persistence.repository;

import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyProtocol;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface EmergencyProtocolRepository
        extends JpaRepository<EmergencyProtocol, String>, JpaSpecificationExecutor<EmergencyProtocol> {

    List<EmergencyProtocol> findByIsActiveOrderByPriorityAscEmergencyTypeAsc(boolean isActive);

    List<EmergencyProtocol> findAllByOrderByPriorityAscEmergencyTypeAsc();

    Optional<EmergencyProtocol> findByName(String name);

    Optional<EmergencyProtocol> findByEmergencyTypeAndSeverity(EmergencyType emergencyType, EmergencySeverity severity);
}
