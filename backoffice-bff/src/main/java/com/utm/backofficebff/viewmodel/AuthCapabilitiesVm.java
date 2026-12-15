package com.utm.backofficebff.viewmodel;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Schema(description = "Authoritative operator identity, canonical 4-role UTM assignments, and RBAC capabilities")
public record AuthCapabilitiesVm(
        @Schema(description = "Authenticated operator profile")
        AuthenticatedUser user,
        @Schema(description = "Canonical UTM roles assigned to this operator (admin, atc, hub_operator, pilot)")
        List<String> roles,
        @Schema(description = "Authoritative capability flags evaluated against backend RBAC rules")
        Map<String, Boolean> capabilities,
        @Schema(description = "Timestamp when capabilities were evaluated")
        Instant asOf
) {
}
