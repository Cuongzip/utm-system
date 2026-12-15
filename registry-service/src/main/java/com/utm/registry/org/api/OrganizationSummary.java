package com.utm.registry.org.api;

public record OrganizationSummary(
        String id,
        String name,
        String registrationNumber,
        String type,
        String status
) {
}
