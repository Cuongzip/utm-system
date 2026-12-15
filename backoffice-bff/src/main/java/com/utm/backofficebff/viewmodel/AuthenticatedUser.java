package com.utm.backofficebff.viewmodel;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "Authenticated operator profile returned by the BFF session")
public record AuthenticatedUser(
        @Schema(description = "Keycloak preferred username")
        String username,
        @Schema(description = "Operator email address")
        String email,
        @Schema(description = "Operator display full name")
        String fullName,
        @Schema(description = "Assigned realm roles")
        List<String> roles,
        @Schema(description = "Associated organization UUID when present")
        String orgId
) {
    public static AuthenticatedUser anonymous() {
        return new AuthenticatedUser("anonymous", null, null, List.of(), null);
    }
}
