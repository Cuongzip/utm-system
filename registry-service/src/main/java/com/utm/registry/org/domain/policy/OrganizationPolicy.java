package com.utm.registry.org.domain.policy;

import com.utm.registry.org.domain.model.OrganizationStatus;

import java.util.Locale;

public final class OrganizationPolicy {

    private OrganizationPolicy() {
    }

    public static boolean isDeactivating(OrganizationStatus currentStatus, OrganizationStatus requestedStatus) {
        return requestedStatus != null
                && requestedStatus != OrganizationStatus.ACTIVE
                && currentStatus == OrganizationStatus.ACTIVE;
    }

    public static String normalizeRegistrationNumber(String registrationNumber) {
        if (registrationNumber == null || registrationNumber.isBlank()) {
            return null;
        }
        return registrationNumber.trim().toUpperCase(Locale.ROOT);
    }
}
