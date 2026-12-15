package com.utm.registry.hub.application;

import com.utm.registry.hub.api.HubQueryPort;
import com.utm.registry.hub.api.HubSummary;
import com.utm.registry.hub.infrastructure.persistence.repository.HubRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class HubQueryService implements HubQueryPort {

    private final HubRepository hubRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<HubSummary> findById(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }
        return hubRepository.findById(hubId.trim())
                .map(hub -> new HubSummary(
                        hub.getId(),
                        hub.getCode(),
                        hub.getName(),
                        hub.getStatus() != null ? hub.getStatus().getValue() : "active"));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsById(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return false;
        }
        return hubRepository.existsById(hubId.trim());
    }
}
