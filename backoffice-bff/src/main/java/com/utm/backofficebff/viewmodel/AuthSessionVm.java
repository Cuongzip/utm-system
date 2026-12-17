package com.utm.backofficebff.viewmodel;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

@Schema(description = "Optional operator session status, identity, canonical roles, and RBAC capabilities")
public record AuthSessionVm(
        @Schema(description = "Whether the request carries an active authenticated BFF session")
        boolean authenticated,
        @Schema(description = "Authenticated operator profile when signed in")
        AuthenticatedUser user,
        @Schema(description = "Canonical UTM roles assigned to this operator (admin, atc, hub_operator, pilot)")
        List<String> roles,
        @Schema(description = "Authoritative capability flags evaluated against backend RBAC rules")
        Map<String, Boolean> capabilities
) {
    public static AuthSessionVm unauthenticated() {
        return new AuthSessionVm(false, null, List.of(), Map.of());
    }
}
