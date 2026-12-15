package com.utm.flightops.flight.api.viewmodel.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AirspacePathCheckResultVm(
        boolean safe,
        List<AirspacePathViolationVm> violations
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AirspacePathViolationVm(
            String zoneId,
            @JsonAlias("name") String zoneName,
            String zoneType,
            String reason,
            String restriction,
            String zoneReason,
            String verticalReference,
            String severity
    ) {
        public AirspacePathViolationVm(String zoneId, String zoneName, String zoneType, String reason) {
            this(zoneId, zoneName, zoneType, reason, null, null, null, null);
        }

        public boolean isBlockingAuthorization() {
            if ("prohibited".equalsIgnoreCase(restriction) || "conditional".equalsIgnoreCase(restriction)) {
                return true;
            }
            if ("critical".equalsIgnoreCase(severity)) {
                return true;
            }
            return zoneType != null && ("no_fly_zone".equalsIgnoreCase(zoneType)
                    || "prohibited".equalsIgnoreCase(zoneType)
                    || "emergency_exclusion".equalsIgnoreCase(zoneType));
        }
    }
}
