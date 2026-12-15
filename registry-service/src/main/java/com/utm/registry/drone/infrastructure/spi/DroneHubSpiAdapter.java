package com.utm.registry.drone.infrastructure.spi;

import com.utm.registry.drone.domain.model.DroneStatus;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneRepository;
import com.utm.registry.hub.api.HubDeletionGuard;
import com.utm.registry.hub.api.HubOccupancyProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@RequiredArgsConstructor
public class DroneHubSpiAdapter implements HubOccupancyProvider, HubDeletionGuard {

    private final DroneRepository droneRepository;

    @Override
    @Transactional(readOnly = true)
    public int countStationedDronesAtHub(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return 0;
        }
        long count = droneRepository.countStationedAtHub(hubId.trim());
        return (int) Math.min(Math.max(0L, count), Integer.MAX_VALUE);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasActiveDronesAtHub(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return false;
        }
        return droneRepository.existsByHubIdAndStatus(hubId.trim(), DroneStatus.IN_FLIGHT);
    }
}
