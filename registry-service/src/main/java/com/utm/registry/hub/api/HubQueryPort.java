package com.utm.registry.hub.api;

import java.util.Optional;

public interface HubQueryPort {

    Optional<HubSummary> findById(String hubId);

    boolean existsById(String hubId);
}
