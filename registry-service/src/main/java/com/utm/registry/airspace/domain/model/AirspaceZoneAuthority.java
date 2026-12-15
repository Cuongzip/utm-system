package com.utm.registry.airspace.domain.model;

import com.utm.registry.airspace.domain.model.AirspaceAuthorityPurpose;

public record AirspaceZoneAuthority(
        String name,
        String service,
        String email,
        String contactName,
        String siteUrl,
        String phone,
        AirspaceAuthorityPurpose purpose,
        String intervalBefore
) {
}
