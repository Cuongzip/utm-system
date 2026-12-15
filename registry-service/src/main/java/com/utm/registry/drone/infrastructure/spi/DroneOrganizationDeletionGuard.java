package com.utm.registry.drone.infrastructure.spi;

import com.utm.registry.drone.domain.model.DroneStatus;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneRepository;
import com.utm.registry.org.api.OrganizationDeletionGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class DroneOrganizationDeletionGuard implements OrganizationDeletionGuard {

    private final DroneRepository droneRepository;

    @Override
    @Transactional(readOnly = true)
    public boolean hasActiveInFlightDrones(String organizationId) {
        if (organizationId == null || organizationId.isBlank()) {
            return false;
        }
        return droneRepository.existsByOwnerIdAndStatus(organizationId.trim(), DroneStatus.IN_FLIGHT);
    }
}
