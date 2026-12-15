package com.utm.backofficebff.controller;

import com.utm.backofficebff.service.BffAuthenticatedUserExtractor;
import com.utm.backofficebff.viewmodel.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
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

    public AuthenticationController(BffAuthenticatedUserExtractor userExtractor) {
        this.userExtractor = userExtractor;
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
}
