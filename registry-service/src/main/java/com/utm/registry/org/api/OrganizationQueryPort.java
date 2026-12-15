package com.utm.registry.org.api;

import java.util.Optional;

public interface OrganizationQueryPort {

    Optional<OrganizationSummary> findById(String organizationId);

    boolean existsById(String organizationId);
}
