package com.utm.registry.org.api;

public interface OrganizationDeletionGuard {

    boolean hasActiveInFlightDrones(String organizationId);
}
