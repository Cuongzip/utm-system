package com.utm.airspace.model;

import com.utm.airspace.model.enumeration.AirspaceAuthorityPurpose;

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
