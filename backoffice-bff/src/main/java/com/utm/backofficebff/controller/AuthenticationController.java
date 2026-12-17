package com.utm.backofficebff.controller;

import com.utm.backofficebff.service.BffAuthenticatedUserExtractor;
import com.utm.backofficebff.service.BffCapabilityMatrix;
import com.utm.backofficebff.viewmodel.AuthSessionVm;
import com.utm.backofficebff.viewmodel.AuthenticatedUser;
import com.utm.contracts.security.UtmRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Set;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "BFF Authentication", description = "Session-backed operator identity endpoints exposed by backoffice-bff")
public class AuthenticationController {

    private final BffAuthenticatedUserExtractor userExtractor;
    private final BffCapabilityMatrix capabilityMatrix;

    public AuthenticationController(
            BffAuthenticatedUserExtractor userExtractor,
            BffCapabilityMatrix capabilityMatrix) {
        this.userExtractor = userExtractor;
        this.capabilityMatrix = capabilityMatrix;
    }

    @GetMapping("/authentication/user")
    @Operation(
            summary = "Get authenticated session user",
            description = "Return the sanitized operator profile derived from the current Redis WebSession without exposing OAuth2 tokens.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Authenticated operator profile returned",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuthenticatedUser.class))),
            @ApiResponse(responseCode = "401", description = "Unauthorized - valid BFF session required", content = @Content)
    })
    public ResponseEntity<AuthenticatedUser> user(@AuthenticationPrincipal OAuth2User principal) {
        return ResponseEntity.ok(userExtractor.extractUser(principal));
    }

    @GetMapping(value = "/authentication/session", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Get optional session status and capabilities",
            description = "Returns whether an active operator session exists along with sanitized identity, canonical UTM roles, and RBAC capabilities without redirecting or returning 401 when unauthenticated.")
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Session status returned",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuthSessionVm.class)))
    })
    public ResponseEntity<AuthSessionVm> session(@AuthenticationPrincipal OAuth2User principal) {
        if (principal == null) {
            return ResponseEntity.ok(AuthSessionVm.unauthenticated());
        }
        Set<UtmRole> canonicalRoles = userExtractor.extractCanonicalRoles(principal);
        List<String> roleNames = userExtractor.toCanonicalRoleNames(canonicalRoles);
        AuthenticatedUser rawUser = userExtractor.extractUser(principal);
        AuthenticatedUser canonicalUser = new AuthenticatedUser(
                rawUser.username(),
                rawUser.email(),
                rawUser.fullName(),
                roleNames,
                rawUser.orgId());
        return ResponseEntity.ok(new AuthSessionVm(
                true,
                canonicalUser,
                roleNames,
                capabilityMatrix.evaluate(canonicalRoles)));
    }
}
