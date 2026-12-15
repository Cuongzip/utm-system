package com.utm.registry.drone.domain.model;

public record DroneComplianceSpec(
        Double mtowKg,
        Double radioFrequencyMhz,
        String cta2063SerialNumber,
        String vnRegistrationId,
        MtowClass mtowClass,
        RegistrationAuthority registrationAuthority
) {
}
