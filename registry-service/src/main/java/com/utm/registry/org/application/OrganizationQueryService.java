package com.utm.registry.org.application;

import com.utm.registry.org.api.OrganizationQueryPort;
import com.utm.registry.org.api.OrganizationSummary;
import com.utm.registry.org.infrastructure.persistence.repository.OrganizationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class OrganizationQueryService implements OrganizationQueryPort {

    private final OrganizationRepository organizationRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<OrganizationSummary> findById(String organizationId) {
        if (organizationId == null || organizationId.isBlank()) {
            return Optional.empty();
        }
        return organizationRepository.findById(organizationId.trim())
                .map(org -> new OrganizationSummary(
                        org.getId(),
                        org.getName(),
                        org.getRegistrationNumber(),
                        org.getType() != null ? org.getType().getValue() : null,
                        org.getStatus() != null ? org.getStatus().getValue() : "active"));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean existsById(String organizationId) {
        if (organizationId == null || organizationId.isBlank()) {
            return false;
        }
        return organizationRepository.existsById(organizationId.trim());
    }
}
